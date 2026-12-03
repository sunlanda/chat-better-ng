package com.chatbetter.knowledge;

import com.chatbetter.auth.AuthPrincipal;
import com.chatbetter.common.ApiException;
import com.chatbetter.knowledge.ingest.IngestionService;
import com.chatbetter.knowledge.ingest.KnowledgeEnricher;
import com.chatbetter.storage.ObjectStorage;
import com.chatbetter.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentServiceTest {

    @Mock
    private KnowledgeDocumentRepository documentRepository;
    @Mock
    private DocumentChapterRepository chapterRepository;
    @Mock
    private KnowledgeChunkRepository chunkRepository;
    @Mock
    private ObjectStorage storage;
    @Mock
    private KnowledgeEnricher enricher;
    @Mock
    private IngestionService ingestionService;

    private DocumentService service;
    private AuthPrincipal principal;

    @BeforeEach
    void setUp() {
        service = new DocumentService(documentRepository, chapterRepository, chunkRepository,
                storage, enricher, ingestionService);
        principal = new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(),
                "admin@example.com", "Admin", UserRole.OWNER);
        lenient().when(enricher.titleFromFileName(anyString())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            int dot = name.lastIndexOf('.');
            return dot > 0 ? name.substring(0, dot) : name;
        });
    }

    @Test
    void storesAllowedFileAndPersistsMetadata() {
        MockMultipartFile file = new MockMultipartFile("files", "manual.pdf", "application/pdf",
                "pdf-bytes".getBytes(StandardCharsets.UTF_8));
        when(documentRepository.save(any(KnowledgeDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UploadResponse response = service.upload(List.of(file), principal);

        assertThat(response.documents()).hasSize(1);
        assertThat(response.errors()).isEmpty();
        DocumentResponse document = response.documents().get(0);
        assertThat(document.fileName()).isEqualTo("manual.pdf");
        assertThat(document.status()).isEqualTo(DocumentStatus.UPLOADED);
        verify(storage).put(
                org.mockito.ArgumentMatchers.argThat(key ->
                        key.startsWith("tenants/" + principal.tenantId() + "/documents/")),
                any(),
                eq((long) file.getSize()),
                eq("application/pdf"));
    }

    @Test
    void rejectsUnsupportedExtensionWithoutTouchingStorage() {
        MockMultipartFile file = new MockMultipartFile("files", "virus.exe", "application/octet-stream",
                new byte[]{1, 2, 3});

        UploadResponse response = service.upload(List.of(file), principal);

        assertThat(response.documents()).isEmpty();
        assertThat(response.errors()).hasSize(1);
        assertThat(response.errors().get(0).fileName()).isEqualTo("virus.exe");
        assertThat(response.errors().get(0).message()).contains("仅支持");
        verify(storage, never()).put(anyString(), any(), anyLong(), anyString());
    }

    @Test
    void rejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("files", "empty.pdf", "application/pdf", new byte[0]);

        UploadResponse response = service.upload(List.of(file), principal);

        assertThat(response.errors()).hasSize(1);
        assertThat(response.errors().get(0).message()).contains("文件为空");
    }

    @Test
    void rejectsFilesOverThirtyMegabytes() {
        MultipartFile file = org.mockito.Mockito.mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("huge.pdf");
        when(file.getSize()).thenReturn(30L * 1024 * 1024 + 1);

        UploadResponse response = service.upload(List.of(file), principal);

        assertThat(response.errors()).hasSize(1);
        assertThat(response.errors().get(0).message()).contains("30 MB");
        verify(storage, never()).put(anyString(), any(), anyLong(), anyString());
    }

    @Test
    void rejectsMoreThanTwentyFiles() {
        List<MultipartFile> files = java.util.stream.IntStream.range(0, 21)
                .mapToObj(i -> (MultipartFile) new MockMultipartFile(
                        "files", "doc" + i + ".txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8)))
                .toList();

        assertThatThrownBy(() -> service.upload(files, principal))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("TOO_MANY_FILES"));
    }

    @Test
    void rejectsEmptySelection() {
        assertThatThrownBy(() -> service.upload(List.of(), principal))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("NO_FILES"));
    }

    @Test
    void sanitizesPathTraversalInFilenames() {
        MockMultipartFile file = new MockMultipartFile("files", "../../etc/passwd.txt", "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8));
        when(documentRepository.save(any(KnowledgeDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UploadResponse response = service.upload(List.of(file), principal);

        assertThat(response.documents()).hasSize(1);
        assertThat(response.documents().get(0).fileName()).isEqualTo("passwd.txt");
    }

    @Test
    void refusesToDeleteDocumentsThatAreBeingLearned() {
        KnowledgeDocument document = document(DocumentStatus.PROCESSING);
        when(documentRepository.findById(document.getId())).thenReturn(Optional.of(document));

        assertThatThrownBy(() -> service.delete(document.getId()))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("DOCUMENT_BUSY"));
        verify(documentRepository, never()).delete(any());
    }

    @Test
    void deletesChunksChaptersAndStoredObject() {
        KnowledgeDocument document = document(DocumentStatus.READY);
        when(documentRepository.findById(document.getId())).thenReturn(Optional.of(document));

        service.delete(document.getId());

        verify(chunkRepository).deleteByDocumentId(document.getId());
        verify(chapterRepository).deleteByDocumentId(document.getId());
        verify(documentRepository).delete(document);
        verify(storage).delete(document.getObjectKey());
    }

    @Test
    void detailReturnsNotFoundForUnknownIds() {
        UUID id = UUID.randomUUID();
        when(documentRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detail(id))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo("DOCUMENT_NOT_FOUND"));
    }

    private KnowledgeDocument document(DocumentStatus status) {
        KnowledgeDocument document = new KnowledgeDocument();
        document.setTenantId(principal.tenantId());
        document.setFileName("manual.pdf");
        document.setContentType("application/pdf");
        document.setSizeBytes(10);
        document.setObjectKey("tenants/" + principal.tenantId() + "/documents/" + document.getId() + "/manual.pdf");
        document.setStatus(status);
        return document;
    }
}
