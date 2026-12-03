package com.chatbetter.tenant;

import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.KnowledgeDocument;
import com.chatbetter.knowledge.KnowledgeDocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class TenantIsolationTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private KnowledgeDocumentRepository documentRepository;

    private Tenant tenantA;
    private Tenant tenantB;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        documentRepository.deleteAll();
        tenantRepository.deleteAll();

        tenantA = tenantRepository.save(newTenant("tenant-a"));
        tenantB = tenantRepository.save(newTenant("tenant-b"));
    }

    @Test
    void discriminatorHidesOtherTenantsRows() {
        TenantContext.set(tenantA.getId());
        try {
            documentRepository.save(newDocument("a.pdf"));
        } finally {
            TenantContext.clear();
        }
        TenantContext.set(tenantB.getId());
        try {
            documentRepository.save(newDocument("b.pdf"));
        } finally {
            TenantContext.clear();
        }

        TenantContext.set(tenantA.getId());
        try {
            List<KnowledgeDocument> visible = documentRepository.findAll();
            assertThat(visible).hasSize(1);
            assertThat(visible.get(0).getFileName()).isEqualTo("a.pdf");
            assertThat(documentRepository.findAll().get(0).getTenantId()).isEqualTo(tenantA.getId());
        } finally {
            TenantContext.clear();
        }
    }

    private Tenant newTenant(String slug) {
        Tenant tenant = new Tenant();
        tenant.setSlug(slug);
        tenant.setName(slug);
        tenant.setPublicKey("pk_" + slug);
        tenant.setAllowedOrigins(List.of("*"));
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        return tenant;
    }

    private KnowledgeDocument newDocument(String name) {
        KnowledgeDocument document = new KnowledgeDocument();
        document.setFileName(name);
        document.setContentType("application/pdf");
        document.setSizeBytes(10);
        document.setObjectKey("tenants/" + UUID.randomUUID() + "/" + name);
        document.setStatus(DocumentStatus.UPLOADED);
        document.setTitle(name);
        return document;
    }
}
