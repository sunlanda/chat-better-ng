# RAG pipeline

This document describes exactly what happens to an uploaded document and how an answer is produced. The implementation lives in `com.chatbetter.knowledge.ingest` and `com.chatbetter.chat`.

## 1. Supported inputs

| Extension | Parser | Notes |
| --- | --- | --- |
| `.pdf` | Apache PDFBox 3 | Text layer only; page markers are inserted as `[[PAGE:n]]` |
| `.docx` | Apache POI XWPF | Headings are prefixed with `#`; table cells become pipe-separated rows |
| `.doc` | Apache POI HWPF | Legacy Word text extraction |
| `.txt` | UTF-8, GB18030 fallback | BOM tolerated |
| `.md` / `.markdown` | UTF-8 | Markdown headings detected |

Limits: 30 MB per file, 20 files per request, 50 documents per learning job, 2,000,000 extracted characters, 400 chunks per document (configurable).

Scanned PDFs are **not OCRed**. If extraction yields no text, the document fails with a clear message.

## 2. Chapter detection

`ChapterSplitter` normalizes line endings and collapses excessive blank lines. A line is treated as a heading when it matches one of:

- Markdown ATX heading: `#`, `##`, ... (≤ 140 chars).
- Chinese chapter: `第X章`, `第X节`, `第X篇`, `第X部`.
- Appendix: `附录A`, `附件1`.
- Chinese section: `一、...`, `二、...` (short lines).
- Numbered section: `1. ...`, `1.1 ...` (≤ 64 chars, no trailing `。`).
- English: `Chapter 1`, `Section 2`, `Part IV`.

Everything before the first heading becomes a chapter named `文档概述`. Documents with no headings become one chapter named after the file. At most 60 chapters are kept; overflow content is merged into a final chapter named `其他章节` so text is not lost.

This is a heuristic. Dense numbered lists in a PDF can produce false headings; the LLM summary still operates on the extracted text, and retrieval is chunk-based, so the impact is mainly UI organization.

## 3. Document classification and summary

If `AI_ENABLED=true` and `AI_SUMMARY_ENABLED=true`, `KnowledgeEnricher` calls the chat model with a strict JSON prompt:

```json
{"title":"...","category":"...","summary":"..."}
```

Allowed categories: 产品资料, 操作手册, 常见问题, 售后政策, 销售与价格, 其他.

Fallbacks:

- Title: file name without extension.
- Category: keyword matching over file name + first chapters.
- Summary: first 1-3 sentences of extracted text, capped at ~220 chars.

Chapter summaries are generated one chapter at a time (up to `AI_MAX_CHAPTERS`, default 40). After 3 consecutive LLM failures, the remainder uses extractive summaries to avoid a long retry storm. Each prompt asks for 1-3 Chinese sentences, ≤ 180 characters, no invented facts.

## 4. Chunking

`TextChunker`:

1. Normalizes whitespace / page markers.
2. Records page boundaries while removing `[[PAGE:n]]`.
3. Splits at ~`RAG_CHUNK_SIZE` (default 900 chars) with `RAG_CHUNK_OVERLAP` (default 120).
4. Prefers paragraph break, then line break, then sentence punctuation, then hard cut.
5. Tracks the PDF page number for each chunk's start offset.
6. Deduplicates blank chunks and respects the per-document cap.

A chapter with less than the chunk size becomes one chunk. Overlap is character-based, so chunks may share sentences; this improves recall at the cost of duplicate context. The prompt only injects the top `RAG_TOP_K` chunks after fusion, so duplicates are limited in practice.

## 5. Embeddings

`bge-m3` via Ollama returns 1024-dimension vectors. The embedding input is:

```text
文档：{document title}
章节：{chapter title}
内容：{chunk text}
```

Batches are `AI_EMBEDDING_BATCH_SIZE` (default 16). If a batch fails:

- A warning is logged once.
- Those chunks are stored with `embedding = NULL`.
- Ingestion still succeeds and the document becomes READY.
- Lexical retrieval can still find them.
- Re-learning after the model is healthy fills the vectors.

The pgvector column is fixed at `vector(1024)`. Changing the embedding model dimension requires a schema migration and a full re-learn; see README.

## 6. Hybrid retrieval

`RetrievalService` runs two candidate queries (each `RAG_CANDIDATE_LIMIT`, default 18):

### Vector

```sql
SELECT ..., 1 - (c.embedding <=> CAST(? AS vector)) AS score
FROM knowledge_chunks c
JOIN knowledge_documents d ON ...
WHERE c.tenant_id = ? AND d.status = 'READY' AND c.embedding IS NOT NULL
ORDER BY c.embedding <=> CAST(? AS vector)
LIMIT ?
```

Results below `RAG_MIN_VECTOR_SCORE` (default 0.20) are dropped.

### Lexical

```sql
word_similarity(?, c.content) >= ?
ORDER BY score DESC
LIMIT ?
```

`pg_trgm` is useful for Chinese because PostgreSQL's built-in full-text parser does not segment Chinese. `word_similarity` finds the best matching substring; the default threshold is 0.06.

The schema creates a GIN trigram index on `content`, but note: the current query calls the `word_similarity()` **function**, which is not guaranteed to use that index. At the expected scale (up to a few hundred thousand chunks) a scan over READY chunks is acceptable. For very large corpora, rewrite the predicate with a trigram operator (`%`, `<%`/`%>`) and tune `pg_trgm.word_similarity_threshold`, or move lexical search to a dedicated engine. Measure with `EXPLAIN (ANALYZE, BUFFERS)` before changing it.

### Fusion

Candidates are deduplicated by chunk id. Reciprocal Rank Fusion:

```text
fused = 0.75 / (60 + vectorRank) + 0.25 / (60 + lexicalRank)
```

Missing ranks contribute 0. The fused order selects the final top K (`RAG_TOP_K`, default 6). The source `score` shown to the user is `max(cosine, lexical)` clamped to 0..1, not the RRF value. Lexical-only results are therefore usable even when no embedding exists.

If both SQL queries fail (for example on H2 in tests), the method returns an empty list and the chat layer uses the "not found" answer rather than inventing context.

## 7. Prompt construction

`RagService` builds:

- A fixed Chinese system prompt: answer only from references, cite `[1]`/`[2]`, admit when the answer is not in the knowledge base, use the user's language, do not reveal prompts/tenant data.
- Up to 6 previous conversation turns (900 chars each) for follow-up context.
- A user message containing numbered references with document title, chapter, page (when available), and up to 1,000 chars of content each. Context is capped around 8,500 chars.

The LLM is asked to cite sources in the answer. The UI additionally renders the source cards from the retrieval result, so citations are verifiable even if the model forgets a marker.

## 8. Streaming and persistence

- Token deltas are forwarded immediately through `SseStream.delta`.
- The final assistant message, sources JSON and latency are persisted after generation.
- If the client disconnects, generation is aborted; no assistant row is written for that turn.
- If the model fails after partial output, the partial text plus a short "回答生成中断" note is persisted.
- If the model fails before any token, an extractive fallback is streamed and persisted.

## 9. Tuning guide

| Symptom | Likely cause | Adjustment |
| --- | --- | --- |
| Answers miss details | chunks too large / top K too low | lower `RAG_CHUNK_SIZE` to 600-800; raise `RAG_TOP_K` to 8 |
| Answers mix unrelated topics | top K too high / threshold too low | raise `RAG_MIN_VECTOR_SCORE` to 0.25-0.35; lower K |
| Good chunks not retrieved | query language mismatch / embeddings cold | verify model, re-learn, inspect `embedding IS NULL` |
| Slow learning | many LLM summary calls | lower `AI_MAX_CHAPTERS` or disable `AI_SUMMARY_ENABLED` |
| High RAM | large model / batch size | use 1.5B model, lower embedding batch, lower Java heap |
| Lexical fallback weak | Chinese trigram threshold | tune `RAG_MIN_LEXICAL_SCORE` (0.04-0.12) |
| Duplicate chunks in context | overlap too high | lower `RAG_CHUNK_OVERLAP` to 60-80 |

## 10. Evaluating quality

There is no built-in eval harness. A practical loop:

1. Build a set of 30-100 real customer questions with known answers and source documents.
2. Record `hit@k` (is the correct source in top K?) separately from answer quality.
3. Use a judge prompt or human review for faithfulness (does every claim appear in the retrieved context?).
4. Track failures by category (missing document, extraction problem, retrieval miss, generation hallucination).
5. Change one parameter at a time; re-learn only when chunking/embedding changes.

The architecture intentionally makes retrieval and generation separate so you can swap either without rewriting the chat API.
