package com.chatbetter.knowledge;

import com.chatbetter.auth.AuthPrincipal;
import com.chatbetter.common.ApiException;
import com.chatbetter.common.PageResponse;
import com.chatbetter.knowledge.ingest.DocumentTextExtractor;
import com.chatbetter.knowledge.ingest.IngestionService;
import com.chatbetter.knowledge.ingest.KnowledgeEnricher;
import com.chatbetter.storage.ObjectStorage;
import com.chatbetter.storage.StorageKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final int MAX_FILES_PER_REQUEST = 20;
    private static final long MAX_FILE_BYTES = 30L * 1024 * 1024;

    private final KnowledgeDocumentRepository documentRepository;
    private final DocumentChapterRepository chapterRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final ObjectStorage storage;
    private final KnowledgeEnricher enricher;
    private final IngestionService ingestionService;

    public DocumentService(KnowledgeDocumentRepository documentRepository,
                           DocumentChapterRepository chapterRepository,
                           KnowledgeChunkRepository chunkRepository,
                           ObjectStorage storage,
                           KnowledgeEnricher enricher,
                           IngestionService ingestionService) {
        this.documentRepository = documentRepository;
        this.chapterRepository = chapterRepository;
        this.chunkRepository = chunkRepository;
        this.storage = storage;
        this.enricher = enricher;
        this.ingestionService = ingestionService;
    }

    public UploadResponse upload(List<MultipartFile> files, AuthPrincipal principal) {
        if (files == null || files.isEmpty()) {
            throw ApiException.badRequest("NO_FILES", "请选择至少一个文件");
        }
        if (files.size() > MAX_FILES_PER_REQUEST) {
            throw ApiException.badRequest("TOO_MANY_FILES", "单次最多上传 " + MAX_FILES_PER_REQUEST + " 个文件");
        }
        List<DocumentResponse> documents = new ArrayList<>();
        List<UploadResponse.UploadError> errors = new ArrayList<>();
        for (MultipartFile file : files) {
            String original = file.getOriginalFilename();
            try {
                documents.add(uploadOne(file, original, principal));
            } catch (ApiException e) {
                errors.add(new UploadResponse.UploadError(original == null ? "未命名文件" : original, e.getMessage()));
            } catch (Exception e) {
                log.error("Upload failed for {}", original, e);
                errors.add(new UploadResponse.UploadError(original == null ? "未命名文件" : original, "上传失败，请重试"));
            }
        }
        return new UploadResponse(documents, errors);
    }

    private DocumentResponse uploadOne(MultipartFile file, String original, AuthPrincipal principal) {
        if (file.isEmpty()) {
            throw ApiException.badRequest("EMPTY_FILE", "文件为空");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw ApiException.badRequest("FILE_TOO_LARGE", "单个文件不能超过 30 MB");
        }
        String displayName = cleanDisplayName(original);
        if (!DocumentTextExtractor.isSupported(displayName)) {
            throw ApiException.badRequest("UNSUPPORTED_FILE", "仅支持 PDF、Word (.doc/.docx)、TXT、Markdown");
        }

        KnowledgeDocument document = new KnowledgeDocument();
        document.setTenantId(principal.tenantId());
        document.setFileName(displayName);
        document.setContentType(contentType(displayName, file.getContentType()));
        document.setSizeBytes(file.getSize());
        document.setObjectKey(StorageKeys.document(principal.tenantId(), document.getId(), displayName));
        document.setStatus(DocumentStatus.UPLOADED);
        document.setTitle(enricher.titleFromFileName(displayName));
        document.setUploadedBy(principal.userId());

        try (InputStream input = file.getInputStream()) {
            storage.put(document.getObjectKey(), input, file.getSize(), document.getContentType());
        } catch (Exception e) {
            storage.delete(document.getObjectKey());
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_FAILED",
                    "文件存储失败，请检查对象存储配置", e);
        }

        try {
            KnowledgeDocument saved = documentRepository.save(document);
            return DocumentResponse.from(saved);
        } catch (RuntimeException e) {
            storage.delete(document.getObjectKey());
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentResponse> list(int page, int size, DocumentStatus status, String q) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String query = q == null || q.isBlank() ? null : q.strip();
        PageRequest pageRequest = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<KnowledgeDocument> result = query == null
                ? documentRepository.searchWithoutTerm(status, pageRequest)
                : documentRepository.search(status, query, pageRequest);
        return PageResponse.from(result, DocumentResponse::from);
    }

    @Transactional(readOnly = true)
    public DocumentDetailResponse detail(UUID documentId) {
        KnowledgeDocument document = requireDocument(documentId);
        List<ChapterResponse> chapters = chapterRepository.findByDocumentIdOrderByOrdinalAsc(documentId)
                .stream().map(ChapterResponse::from).toList();
        return new DocumentDetailResponse(DocumentResponse.from(document), chapters);
    }

    @Transactional(readOnly = true)
    public KnowledgeDocument requireDocument(UUID documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "文档不存在或无权访问"));
    }

    @Transactional
    public void delete(UUID documentId) {
        KnowledgeDocument document = requireDocument(documentId);
        if (document.getStatus() == DocumentStatus.PROCESSING) {
            throw ApiException.conflict("DOCUMENT_BUSY", "文档正在学习，暂不能删除");
        }
        chunkRepository.deleteByDocumentId(documentId);
        chapterRepository.deleteByDocumentId(documentId);
        documentRepository.delete(document);
        storage.delete(document.getObjectKey());
    }

    public StoredDownload download(UUID documentId) {
        KnowledgeDocument document = requireDocument(documentId);
        return new StoredDownload(document, storage.get(document.getObjectKey()));
    }

    public LearnResponse learn(LearnRequest request, AuthPrincipal principal) {
        return ingestionService.start(principal.tenantId(), principal.userId(), request.documentIds());
    }

    private String cleanDisplayName(String original) {
        String value = original == null || original.isBlank() ? "document" : original;
        value = value.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        if (slash >= 0) {
            value = value.substring(slash + 1);
        }
        value = value.replaceAll("[\\u0000-\\u001f\\u007f]", "").strip();
        if (value.length() > 240) {
            int dot = value.lastIndexOf('.');
            String extension = dot >= 0 ? value.substring(dot) : "";
            value = value.substring(0, Math.max(1, 240 - extension.length())) + extension;
        }
        return value.isBlank() ? "document" : value;
    }

    private String contentType(String fileName, String supplied) {
        String ext = DocumentTextExtractor.extensionOf(fileName);
        String mapped = switch (ext) {
            case "pdf" -> "application/pdf";
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "txt" -> "text/plain";
            case "md", "markdown" -> "text/markdown";
            default -> null;
        };
        if (mapped != null) {
            return mapped;
        }
        if (supplied != null && supplied.length() <= 120) {
            return supplied.toLowerCase(Locale.ROOT);
        }
        return "application/octet-stream";
    }

    public record StoredDownload(KnowledgeDocument document, InputStream stream) {
    }
}
