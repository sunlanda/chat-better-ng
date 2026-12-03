package com.chatbetter.knowledge;

import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the split between the "no search term" and "search term" queries.
 * The previously combined query failed on PostgreSQL when the term parameter
 * was null ("function lower(bytea) does not exist"), even though H2 accepted it.
 */
@SpringBootTest
@ActiveProfiles("test")
class DocumentSearchTest {

    @Autowired
    private KnowledgeDocumentRepository documentRepository;
    @Autowired
    private TenantRepository tenantRepository;

    private UUID tenantId;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Tenant tenant = new Tenant();
        tenant.setSlug("search-" + suffix);
        tenant.setName("Search Test");
        tenant.setPublicKey("pk_search_" + suffix);
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant = tenantRepository.save(tenant);
        tenantId = tenant.getId();

        TenantContext.set(tenantId);
        documentRepository.save(document("installation-guide.pdf", "安装指南", "操作手册", DocumentStatus.READY));
        documentRepository.save(document("after-sales-policy.pdf", "售后服务政策", "售后政策", DocumentStatus.READY));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void listsAllDocumentsWithoutSearchTerm() {
        TenantContext.set(tenantId);

        Page<KnowledgeDocument> page = documentRepository.searchWithoutTerm(null, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void filtersByStatusWithoutSearchTerm() {
        TenantContext.set(tenantId);

        assertThat(documentRepository.searchWithoutTerm(DocumentStatus.READY, PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(2);
        assertThat(documentRepository.searchWithoutTerm(DocumentStatus.FAILED, PageRequest.of(0, 10))
                .getTotalElements()).isZero();
    }

    @Test
    void searchesByFileNameTitleAndCategory() {
        TenantContext.set(tenantId);

        assertThat(documentRepository.search(null, "installation", PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.search(null, "安装", PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.search(null, "售后", PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.search(null, "no-such-document", PageRequest.of(0, 10))
                .getTotalElements()).isZero();
    }

    @Test
    void combinesSearchTermAndStatus() {
        TenantContext.set(tenantId);

        assertThat(documentRepository.search(DocumentStatus.READY, "installation", PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.search(DocumentStatus.FAILED, "installation", PageRequest.of(0, 10))
                .getTotalElements()).isZero();
    }

    @Test
    void neverReturnsDocumentsFromAnotherTenant() {
        TenantContext.clear();
        Tenant other = new Tenant();
        other.setSlug("search-other-" + UUID.randomUUID().toString().substring(0, 6));
        other.setName("Other");
        other.setPublicKey("pk_other_" + UUID.randomUUID().toString().substring(0, 8));
        other.setAllowedOrigins(List.of());
        other.setWidgetTitle("Assistant");
        other.setWelcomeMessage("Hello");
        other = tenantRepository.save(other);

        TenantContext.set(other.getId());
        documentRepository.save(document("other-only.pdf", "其他租户", "其他", DocumentStatus.READY));

        TenantContext.set(tenantId);
        assertThat(documentRepository.searchWithoutTerm(null, PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(2);
        assertThat(documentRepository.search(null, "other-only", PageRequest.of(0, 10))
                .getTotalElements()).isZero();
    }

    private KnowledgeDocument document(String fileName, String title, String category, DocumentStatus status) {
        KnowledgeDocument document = new KnowledgeDocument();
        document.setFileName(fileName);
        document.setContentType("application/pdf");
        document.setSizeBytes(1024);
        document.setObjectKey("tenants/" + tenantId + "/documents/" + UUID.randomUUID() + "/" + fileName);
        document.setTitle(title);
        document.setCategory(category);
        document.setStatus(status);
        return document;
    }
}
