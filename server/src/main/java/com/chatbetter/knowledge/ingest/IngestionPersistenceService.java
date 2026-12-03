package com.chatbetter.knowledge.ingest;

import com.chatbetter.common.ApiException;
import com.chatbetter.knowledge.DocumentChapter;
import com.chatbetter.knowledge.DocumentChapterRepository;
import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.IngestionJob;
import com.chatbetter.knowledge.IngestionJobRepository;
import com.chatbetter.knowledge.JobStatus;
import com.chatbetter.knowledge.KnowledgeChunk;
import com.chatbetter.knowledge.KnowledgeChunkRepository;
import com.chatbetter.knowledge.KnowledgeDocument;
import com.chatbetter.knowledge.KnowledgeDocumentRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class IngestionPersistenceService {

    private final KnowledgeDocumentRepository documentRepository;
    private final DocumentChapterRepository chapterRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final IngestionJobRepository jobRepository;
    private final JdbcTemplate jdbcTemplate;

    public IngestionPersistenceService(KnowledgeDocumentRepository documentRepository,
                                       DocumentChapterRepository chapterRepository,
                                       KnowledgeChunkRepository chunkRepository,
                                       IngestionJobRepository jobRepository,
                                       JdbcTemplate jdbcTemplate) {
        this.documentRepository = documentRepository;
        this.chapterRepository = chapterRepository;
        this.chunkRepository = chunkRepository;
        this.jobRepository = jobRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public DocumentInput documentInput(UUID documentId) {
        KnowledgeDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "文档不存在"));
        return new DocumentInput(document.getId(), document.getFileName(), document.getObjectKey());
    }

    @Transactional
    public void markProcessing(UUID documentId) {
        KnowledgeDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "文档不存在"));
        document.setStatus(DocumentStatus.PROCESSING);
        document.setErrorMessage(null);
        documentRepository.save(document);
    }

    @Transactional
    public void markFailed(UUID documentId, String errorMessage) {
        documentRepository.findById(documentId).ifPresent(document -> {
            document.setStatus(DocumentStatus.FAILED);
            document.setErrorMessage(truncate(errorMessage, 2_000));
            documentRepository.save(document);
        });
    }

    @Transactional
    public void saveResult(UUID tenantId,
                           UUID documentId,
                           KnowledgeEnricher.DocumentMeta meta,
                           List<PreparedChapter> chapters,
                           List<PreparedChunk> chunks,
                           List<float[]> embeddings) {
        KnowledgeDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "文档不存在"));

        chunkRepository.deleteByDocumentId(documentId);
        chunkRepository.flush();
        chapterRepository.deleteByDocumentId(documentId);
        chapterRepository.flush();

        List<DocumentChapter> chapterEntities = new ArrayList<>();
        for (int i = 0; i < chapters.size(); i++) {
            PreparedChapter chapter = chapters.get(i);
            DocumentChapter entity = new DocumentChapter();
            entity.setTenantId(tenantId);
            entity.setDocumentId(documentId);
            entity.setOrdinal(i + 1);
            entity.setTitle(truncate(chapter.title(), 255));
            entity.setSummary(chapter.summary());
            chapterEntities.add(entity);
        }
        chapterRepository.saveAll(chapterEntities);
        chapterRepository.flush();

        List<KnowledgeChunk> chunkEntities = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            PreparedChunk chunk = chunks.get(i);
            KnowledgeChunk entity = new KnowledgeChunk();
            entity.setTenantId(tenantId);
            entity.setDocumentId(documentId);
            if (chapterEntities.isEmpty()) {
                entity.setChapterId(null);
            } else {
                int chapterIndex = Math.min(Math.max(chunk.chapterIndex(), 0), chapterEntities.size() - 1);
                entity.setChapterId(chapterEntities.get(chapterIndex).getId());
            }
            entity.setOrdinal(i + 1);
            entity.setContent(chunk.content());
            entity.setPageNumber(chunk.pageNumber());
            entity.setCharCount(chunk.content().length());
            chunkEntities.add(entity);
        }
        chunkRepository.saveAll(chunkEntities);
        chunkRepository.flush();

        updateEmbeddings(tenantId, chunkEntities, embeddings);

        document.setTitle(truncate(meta.title(), 255));
        document.setCategory(truncate(meta.category(), 120));
        document.setSummary(meta.summary());
        document.setChapterCount(chapterEntities.size());
        document.setChunkCount(chunkEntities.size());
        document.setStatus(DocumentStatus.READY);
        document.setErrorMessage(null);
        document.setLearnedAt(Instant.now());
        documentRepository.save(document);
    }

    private void updateEmbeddings(UUID tenantId, List<KnowledgeChunk> chunks, List<float[]> embeddings) {
        if (embeddings == null || embeddings.isEmpty()) {
            return;
        }
        List<EmbeddingUpdate> updates = new ArrayList<>();
        for (int i = 0; i < chunks.size() && i < embeddings.size(); i++) {
            float[] vector = embeddings.get(i);
            if (vector != null && vector.length > 0) {
                updates.add(new EmbeddingUpdate(chunks.get(i).getId(), vector));
            }
        }
        if (updates.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(
                "UPDATE knowledge_chunks SET embedding = CAST(? AS vector) WHERE id = ? AND tenant_id = ?",
                updates,
                100,
                (PreparedStatement ps, EmbeddingUpdate update) -> {
                    try {
                        ps.setString(1, toVector(update.vector()));
                        ps.setObject(2, update.chunkId());
                        ps.setObject(3, tenantId);
                    } catch (SQLException e) {
                        throw new IllegalArgumentException(e);
                    }
                });
    }

    private String toVector(float[] vector) {
        StringBuilder builder = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(vector[i]);
        }
        return builder.append(']').toString();
    }

    @Transactional
    public void markJobRunning(UUID jobId) {
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.RUNNING);
            job.setStartedAt(Instant.now());
            jobRepository.save(job);
        });
    }

    @Transactional(readOnly = true)
    public JobSnapshot job(UUID jobId) {
        IngestionJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> ApiException.notFound("JOB_NOT_FOUND", "学习任务不存在"));
        return new JobSnapshot(job.getId(), job.getStatus(), job.getTotal(),
                List.copyOf(job.getDocumentIds()));
    }

    @Transactional
    public void updateJobProgress(UUID jobId, int processed, int failed) {
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setProcessed(processed);
            job.setFailed(failed);
            jobRepository.save(job);
        });
    }

    @Transactional
    public void finishJob(UUID jobId, JobStatus status, int processed, int failed, String errorMessage) {
        jobRepository.findById(jobId).ifPresent(job -> {
            job.setStatus(status);
            job.setProcessed(processed);
            job.setFailed(failed);
            job.setErrorMessage(errorMessage);
            job.setCompletedAt(Instant.now());
            jobRepository.save(job);
        });
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String singleLine = value.replaceAll("\\s+", " ").strip();
        return singleLine.length() > max ? singleLine.substring(0, max) : singleLine;
    }

    public record DocumentInput(UUID id, String fileName, String objectKey) {
    }

    public record PreparedChapter(String title, String summary) {
    }

    public record PreparedChunk(int chapterIndex, String content, Integer pageNumber) {
    }

    public record JobSnapshot(UUID id, JobStatus status, int total, List<UUID> documentIds) {
    }

    private record EmbeddingUpdate(UUID chunkId, float[] vector) {
    }
}
