package com.chatbetter.knowledge.ingest;

import com.chatbetter.ai.EmbeddingService;
import com.chatbetter.common.ApiException;
import com.chatbetter.config.AppProperties;
import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.IngestionJob;
import com.chatbetter.knowledge.IngestionJobRepository;
import com.chatbetter.knowledge.JobStatus;
import com.chatbetter.knowledge.KnowledgeDocument;
import com.chatbetter.knowledge.KnowledgeDocumentRepository;
import com.chatbetter.knowledge.LearnResponse;
import com.chatbetter.storage.ObjectStorage;
import com.chatbetter.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final KnowledgeDocumentRepository documentRepository;
    private final IngestionJobRepository jobRepository;
    private final IngestionPersistenceService persistence;
    private final DocumentTextExtractor extractor;
    private final ChapterSplitter chapterSplitter;
    private final TextChunker chunker;
    private final KnowledgeEnricher enricher;
    private final EmbeddingService embeddingService;
    private final ObjectStorage storage;
    private final AppProperties properties;
    private final ThreadPoolTaskExecutor ingestionExecutor;
    private final TransactionTemplate transactionTemplate;
    private final Set<UUID> activeDocuments = ConcurrentHashMap.newKeySet();

    public IngestionService(KnowledgeDocumentRepository documentRepository,
                            IngestionJobRepository jobRepository,
                            IngestionPersistenceService persistence,
                            DocumentTextExtractor extractor,
                            ChapterSplitter chapterSplitter,
                            TextChunker chunker,
                            KnowledgeEnricher enricher,
                            EmbeddingService embeddingService,
                            ObjectStorage storage,
                            AppProperties properties,
                            @Qualifier("ingestionExecutor") ThreadPoolTaskExecutor ingestionExecutor,
                            org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.documentRepository = documentRepository;
        this.jobRepository = jobRepository;
        this.persistence = persistence;
        this.extractor = extractor;
        this.chapterSplitter = chapterSplitter;
        this.chunker = chunker;
        this.enricher = enricher;
        this.embeddingService = embeddingService;
        this.storage = storage;
        this.properties = properties;
        this.ingestionExecutor = ingestionExecutor;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public LearnResponse start(UUID tenantId, UUID userId, List<UUID> requestedDocumentIds) {
        List<UUID> documentIds = new ArrayList<>(new LinkedHashSet<>(requestedDocumentIds));
        UUID previous = TenantContext.get();
        TenantContext.set(tenantId);
        IngestionJob job;
        try {
            job = transactionTemplate.execute(status -> {
                List<KnowledgeDocument> docs = documentRepository.findAllByIdIn(documentIds);
                if (docs.size() != documentIds.size()) {
                    throw ApiException.notFound("DOCUMENT_NOT_FOUND", "部分文档不存在或无权访问");
                }
                for (KnowledgeDocument doc : docs) {
                    if (doc.getStatus() == DocumentStatus.PROCESSING) {
                        throw ApiException.conflict("DOCUMENT_BUSY", "文档《" + doc.getFileName() + "》正在学习中");
                    }
                }
                List<UUID> reserved = new ArrayList<>();
                for (UUID documentId : documentIds) {
                    if (!activeDocuments.add(documentId)) {
                        reserved.forEach(activeDocuments::remove);
                        throw ApiException.conflict("DOCUMENT_BUSY", "文档正在另一个学习任务中");
                    }
                    reserved.add(documentId);
                }
                IngestionJob created = new IngestionJob();
                created.setTenantId(tenantId);
                created.setStatus(JobStatus.QUEUED);
                created.setTotal(documentIds.size());
                created.setDocumentIds(documentIds);
                created.setCreatedBy(userId);
                return jobRepository.save(created);
            });
        } catch (RuntimeException e) {
            documentIds.forEach(activeDocuments::remove);
            throw e;
        }
        try {
            if (job == null) {
                throw new IllegalStateException("Could not create ingestion job");
            }
            try {
                ingestionExecutor.execute(() -> processJob(tenantId, job.getId()));
            } catch (TaskRejectedException e) {
                documentIds.forEach(activeDocuments::remove);
                persistence.finishJob(job.getId(), JobStatus.FAILED, 0, documentIds.size(), "学习队列已满，请稍后重试");
                throw ApiException.tooManyRequests("学习队列已满，请稍后重试");
            }
            return new LearnResponse(job.getId(), JobStatus.QUEUED, documentIds.size());
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    private void processJob(UUID tenantId, UUID jobId) {
        UUID previous = TenantContext.get();
        TenantContext.set(tenantId);
        int processed = 0;
        int failed = 0;
        List<UUID> documentIds = List.of();
        try {
            persistence.markJobRunning(jobId);
            IngestionPersistenceService.JobSnapshot job = persistence.job(jobId);
            documentIds = job.documentIds();
            for (UUID documentId : documentIds) {
                try {
                    processDocument(tenantId, documentId);
                    processed++;
                    log.info("Ingested document {} for tenant {}", documentId, tenantId);
                } catch (Exception e) {
                    failed++;
                    String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    log.warn("Ingestion failed for document {}: {}", documentId, message, e);
                    try {
                        persistence.markFailed(documentId, message);
                    } catch (Exception markError) {
                        log.warn("Could not mark document {} as failed: {}", documentId, markError.getMessage());
                    }
                } finally {
                    activeDocuments.remove(documentId);
                    try {
                        persistence.updateJobProgress(jobId, processed, failed);
                    } catch (Exception progressError) {
                        log.warn("Could not update progress for job {}: {}", jobId, progressError.getMessage());
                    }
                }
            }
            JobStatus finalStatus = processed == 0 && failed > 0
                    ? JobStatus.FAILED
                    : (failed > 0 ? JobStatus.PARTIAL : JobStatus.COMPLETED);
            String error = failed > 0
                    ? failed + " 个文档学习失败，请打开文档详情查看错误信息"
                    : null;
            persistence.finishJob(jobId, finalStatus, processed, failed, error);
        } catch (Exception e) {
            log.error("Ingestion job {} crashed", jobId, e);
            documentIds.forEach(activeDocuments::remove);
            persistence.finishJob(jobId, JobStatus.FAILED, processed, failed,
                    "学习任务异常终止：" + e.getMessage());
        } finally {
            documentIds.forEach(activeDocuments::remove);
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    private void processDocument(UUID tenantId, UUID documentId) throws Exception {
        IngestionPersistenceService.DocumentInput input = persistence.documentInput(documentId);
        persistence.markProcessing(documentId);

        byte[] bytes;
        try (InputStream stream = storage.get(input.objectKey())) {
            bytes = stream.readAllBytes();
        }
        ExtractedText extracted = extractor.extract(bytes, input.fileName());
        String text = extracted.text() == null ? "" : extracted.text();
        int maxChars = properties.getRag().getMaxExtractedChars();
        if (text.length() > maxChars) {
            text = text.substring(0, maxChars);
        }
        if (text.isBlank()) {
            throw new DocumentParseException("未从文档中提取到文本内容（可能是扫描版 PDF）");
        }

        List<ChapterDraft> chapters = chapterSplitter.split(text, enricher.titleFromFileName(input.fileName()));
        if (chapters.isEmpty()) {
            throw new DocumentParseException("未识别到可学习的章节内容");
        }
        KnowledgeEnricher.DocumentMeta meta = enricher.enrichDocument(input.fileName(), chapters);
        List<String> summaries = enricher.summarizeChapters(chapters);

        List<IngestionPersistenceService.PreparedChapter> preparedChapters = new ArrayList<>();
        for (int i = 0; i < chapters.size(); i++) {
            String summary = i < summaries.size() ? summaries.get(i) : enricher.extractiveSummary(chapters.get(i).content(), 220);
            preparedChapters.add(new IngestionPersistenceService.PreparedChapter(chapters.get(i).title(), summary));
        }

        int maxChunks = properties.getRag().getMaxChunksPerDocument();
        List<IngestionPersistenceService.PreparedChunk> preparedChunks = new ArrayList<>();
        for (int chapterIndex = 0; chapterIndex < chapters.size(); chapterIndex++) {
            int remaining = maxChunks - preparedChunks.size();
            if (remaining <= 0) {
                break;
            }
            ChapterDraft chapter = chapters.get(chapterIndex);
            List<ChunkDraft> drafts = chunker.chunk(
                    chapter.content(),
                    properties.getRag().getChunkSize(),
                    properties.getRag().getChunkOverlap(),
                    remaining
            );
            for (ChunkDraft draft : drafts) {
                preparedChunks.add(new IngestionPersistenceService.PreparedChunk(
                        chapterIndex, draft.content(), draft.pageNumber()));
            }
        }
        if (preparedChunks.isEmpty()) {
            throw new DocumentParseException("文档内容太短，无法生成知识片段");
        }

        List<String> embeddingInputs = new ArrayList<>(preparedChunks.size());
        for (IngestionPersistenceService.PreparedChunk chunk : preparedChunks) {
            String chapterTitle = chapters.get(chunk.chapterIndex()).title();
            embeddingInputs.add("文档：" + meta.title() + "\n章节：" + chapterTitle + "\n内容：" + chunk.content());
        }
        List<float[]> embeddings = embeddingService.embedSafely(embeddingInputs);

        persistence.saveResult(tenantId, documentId, meta, preparedChapters, preparedChunks, embeddings);
    }
}
