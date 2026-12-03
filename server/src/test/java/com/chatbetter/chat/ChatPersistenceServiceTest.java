package com.chatbetter.chat;

import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ChatPersistenceServiceTest {

    @Autowired
    private ChatPersistenceService persistence;
    @Autowired
    private ChatSessionRepository sessionRepository;
    @Autowired
    private ChatMessageRepository messageRepository;
    @Autowired
    private TenantRepository tenantRepository;

    private Tenant tenant;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        String suffix = java.util.UUID.randomUUID().toString().substring(0, 8);

        tenant = new Tenant();
        tenant.setSlug("chat-" + suffix);
        tenant.setName("Chat Test");
        tenant.setPublicKey("pk_chat_" + suffix);
        tenant.setAllowedOrigins(List.of());
        tenant.setWidgetTitle("Assistant");
        tenant.setWelcomeMessage("Hello");
        tenant = tenantRepository.save(tenant);
        TenantContext.set(tenant.getId());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void createsSessionAndStoresTheUserMessage() {
        ChatPersistenceService.PreparedChat prepared = persistence.prepare(
                tenant, new ChatRequest("如何安装？", null, "visitor-0001"));

        assertThat(prepared.sessionId()).isNotNull();
        assertThat(prepared.assistantMessageId()).isNotNull();
        assertThat(prepared.history()).isEmpty();

        List<ChatMessage> messages = messageRepository.findBySessionIdOrderByCreatedAtAsc(prepared.sessionId());
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).getRole()).isEqualTo(MessageRole.USER);
        assertThat(messages.get(0).getContent()).isEqualTo("如何安装？");
    }

    @Test
    void reusesSessionForTheSameVisitorAndExposesHistory() {
        ChatPersistenceService.PreparedChat first = persistence.prepare(
                tenant, new ChatRequest("支持哪些网络？", null, "visitor-0002"));
        persistence.saveAssistant(first.sessionId(), first.assistantMessageId(),
                "支持有线和 Wi-Fi。", List.of(), 42);

        ChatPersistenceService.PreparedChat second = persistence.prepare(
                tenant, new ChatRequest("那安装呢？", first.sessionId().toString(), "visitor-0002"));

        assertThat(second.sessionId()).isEqualTo(first.sessionId());
        assertThat(second.history()).extracting(turn -> turn.role())
                .containsExactly("user", "assistant");
        assertThat(second.history().get(0).content()).isEqualTo("支持哪些网络？");
    }

    @Test
    void createsANewSessionWhenTheVisitorDoesNotMatch() {
        ChatPersistenceService.PreparedChat first = persistence.prepare(
                tenant, new ChatRequest("你好", null, "visitor-0003"));

        ChatPersistenceService.PreparedChat second = persistence.prepare(
                tenant, new ChatRequest("你好", first.sessionId().toString(), "visitor-9999"));

        assertThat(second.sessionId()).isNotEqualTo(first.sessionId());
    }

    @Test
    void createsANewSessionForMalformedSessionIds() {
        ChatPersistenceService.PreparedChat prepared = persistence.prepare(
                tenant, new ChatRequest("你好", "not-a-uuid", "visitor-0004"));

        assertThat(prepared.sessionId()).isNotNull();
    }

    @Test
    void generatesAnonymousVisitorIdWhenMissingOrTooShort() {
        ChatPersistenceService.PreparedChat prepared = persistence.prepare(
                tenant, new ChatRequest("你好", null, "abc"));

        assertThat(prepared.visitorId()).startsWith("anon-");
        assertThat(prepared.visitorId().length()).isGreaterThan(8);
    }

    @Test
    void persistsAssistantAnswerWithSourcesAndLatency() {
        ChatPersistenceService.PreparedChat prepared = persistence.prepare(
                tenant, new ChatRequest("保修多久？", null, "visitor-0005"));

        SourceResponse source = new SourceResponse(
                java.util.UUID.randomUUID(), "手册", "售后", 3, "一年保修", 0.91);
        persistence.saveAssistant(prepared.sessionId(), prepared.assistantMessageId(),
                "产品提供一年保修。", List.of(source), 128);

        List<ChatMessage> messages = messageRepository.findBySessionIdOrderByCreatedAtAsc(prepared.sessionId());
        assertThat(messages).hasSize(2);
        ChatMessage assistant = messages.get(1);
        assertThat(assistant.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(assistant.getContent()).isEqualTo("产品提供一年保修。");
        assertThat(assistant.getLatencyMs()).isEqualTo(128);
        assertThat(assistant.getSourcesJson()).contains("手册").contains("0.91");
    }

    @Test
    void capsHistoryAtTheConfiguredNumberOfMessages() throws InterruptedException {
        ChatPersistenceService.PreparedChat first = persistence.prepare(
                tenant, new ChatRequest("第一问", null, "visitor-0006"));
        for (int i = 0; i < 12; i++) {
            Thread.sleep(2);
            persistence.prepare(tenant, new ChatRequest("追问 " + i, first.sessionId().toString(), "visitor-0006"));
        }
        Thread.sleep(5);

        ChatPersistenceService.PreparedChat last = persistence.prepare(
                tenant, new ChatRequest("最后一问", first.sessionId().toString(), "visitor-0006"));

        assertThat(last.history()).hasSizeLessThanOrEqualTo(8);
        assertThat(last.sessionId()).isEqualTo(first.sessionId());
    }
}
