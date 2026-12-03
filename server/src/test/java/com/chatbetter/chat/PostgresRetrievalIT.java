package com.chatbetter.chat;

import com.chatbetter.ai.EmbeddingService;
import com.chatbetter.knowledge.DocumentStatus;
import com.chatbetter.knowledge.KnowledgeDocument;
import com.chatbetter.knowledge.KnowledgeDocumentRepository;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * PostgreSQL-only checks for the parts H2 cannot execute: pgvector similarity
 * search, pg_trgm lexical search and the real schema/migrations.
 *
 * <p>Run locally against the Compose database:
 * <pre>
 * IT_DB_URL=jdbc:postgresql://localhost:15432/chatbetter \
 * IT_DB_USER=chatbetter IT_DB_PASSWORD=... \
 * mvn -Dtest=PostgresRetrievalIT test
 * </pre>
 * CI provides a pgvector service container and sets the same variables.
 */
@EnabledIfEnvironmentVariable(named = "IT_DB_URL", matches = ".+")
@SpringBootTest(properties = {
        "spring.datasource.url=${IT_DB_URL}",
        "spring.datasource.username=${IT_DB_USER:chatbetter}",
        "spring.datasource.password=${IT_DB_PASSWORD:chatbetter}",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "app.seed.enabled=false",
        "app.ai.enabled=false",
        "app.storage.type=local",
        "app.storage.local.directory=${java.io.tmpdir}/chatbetter-it-uploads"
})
class PostgresRetrievalIT {

    private static final int DIMENSIONS = 1024;

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TenantRepository tenantRepository;
    @Autowired
    private KnowledgeDocumentRepository documentRepository;
    @Autowired
    private RetrievalService retrievalService;

    @MockBean
    private EmbeddingService embeddingService;

    private UUID tenantId;
    private UUID warrantyChunkId;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        jdbcTemplate.execute("delete from chat_messages");
        jdbcTemplate.execute("delete from chat_sessions");
        jdbcTemplate.execute("delete from knowledge_chunks");
        jdbcTemplate.execute("delete from document_chapters");
        jdbcTemplate.execute("delete from knowledge_documents");
        jdbcTemplate.execute("delete from users");
        jdbcTemplate.execute("delete from tenants");

        Tenant tenant = new Tenant();
        tenant.setSlug("it-" + UUID.randomUUID().toString().substring(0, 8));
        tenant.setName("IT Tenant");
        tenant.setPublicKey("pk_it_" + UUID.randomUUID().toString().substring(0, 12));
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant = tenantRepository.save(tenant);
        tenantId = tenant.getId();
        TenantContext.set(tenantId);

        KnowledgeDocument document = new KnowledgeDocument();
        document.setTenantId(tenantId);
        document.setFileName("warranty.md");
        document.setContentType("text/markdown");
        document.setSizeBytes(1024);
        document.setObjectKey("tenants/" + tenantId + "/documents/" + UUID.randomUUID() + "/warranty.md");
        document.setTitle("售后政策");
        document.setCategory("售后政策");
        document.setStatus(DocumentStatus.READY);
        document.setChapterCount(1);
        document.setChunkCount(2);
        documentRepository.save(document);

        warrantyChunkId = insertChunk(document.getId(), 1, "产品自购买之日起提供两年质保，质保期内免费维修。", vector(1.0f));
        insertChunk(document.getId(), 2, "安装时请先连接电源，再使用网线连接路由器。", vector(0.0f));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void vectorSearchRanksTheRelevantChunkFirst() {
        when(embeddingService.embedQuery(anyString())).thenReturn(vector(0.98f));

        List<RetrievedChunk> chunks = retrievalService.retrieve(tenantId, "质保多久？");

        assertThat(chunks).isNotEmpty();
        assertThat(chunks.get(0).id()).isEqualTo(warrantyChunkId);
        assertThat(chunks.get(0).content()).contains("两年质保");
        assertThat(chunks.get(0).score()).isBetween(0.5, 1.0);
    }

    @Test
    void lexicalSearchWorksWithoutEmbedding() {
        when(embeddingService.embedQuery(anyString())).thenReturn(null);

        List<RetrievedChunk> chunks = retrievalService.retrieve(tenantId, "质保多久");

        assertThat(chunks).isNotEmpty();
        assertThat(chunks.get(0).content()).contains("质保");
    }

    @Test
    void searchWithoutTermWorksOnPostgres() {
        assertThat(documentRepository.searchWithoutTerm(null, PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.searchWithoutTerm(DocumentStatus.READY, PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
    }

    @Test
    void searchWithTermWorksOnPostgres() {
        assertThat(documentRepository.search(null, "warranty", PageRequest.of(0, 10))
                .getTotalElements()).isEqualTo(1);
        assertThat(documentRepository.search(null, "不存在", PageRequest.of(0, 10))
                .getTotalElements()).isZero();
    }

    private UUID insertChunk(UUID documentId, int ordinal, String content, float[] embedding) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                        insert into knowledge_chunks
                          (id, tenant_id, document_id, ordinal, content, char_count, embedding, created_at)
                        values (?, ?, ?, ?, ?, ?, cast(? as vector), now())
                        """,
                id, tenantId, documentId, ordinal, content, content.length(), toLiteral(embedding));
        return id;
    }

    private float[] vector(float first) {
        float[] values = new float[DIMENSIONS];
        values[0] = first;
        if (first < 1.0f) {
            values[1] = (float) Math.sqrt(Math.max(0, 1.0 - (double) first * first));
        }
        return values;
    }

    private String toLiteral(float[] values) {
        StringBuilder builder = new StringBuilder(values.length * 10).append('[');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(values[i]);
        }
        return builder.append(']').toString();
    }
}
