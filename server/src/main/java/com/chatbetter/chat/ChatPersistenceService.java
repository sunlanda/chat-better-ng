package com.chatbetter.chat;

import com.chatbetter.ai.ChatTurn;
import com.chatbetter.common.ApiException;
import com.chatbetter.config.AppProperties;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
public class ChatPersistenceService {

    private final ChatSessionRepository sessionRepository;
    private final ChatMessageRepository messageRepository;
    private final ObjectMapper objectMapper;
    private final AppProperties.Rag config;

    public ChatPersistenceService(ChatSessionRepository sessionRepository,
                                  ChatMessageRepository messageRepository,
                                  ObjectMapper objectMapper,
                                  AppProperties properties) {
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.objectMapper = objectMapper;
        this.config = properties.getRag();
    }

    @Transactional
    public PreparedChat prepare(Tenant tenant, ChatRequest request) {
        UUID tenantId = TenantContext.require();
        String visitorId = normalizeVisitor(request.visitorId());
        ChatSession session = findSession(request.sessionId(), visitorId)
                .orElseGet(() -> {
                    ChatSession created = new ChatSession();
                    created.setTenantId(tenantId);
                    created.setVisitorId(visitorId);
                    return sessionRepository.save(created);
                });

        List<ChatMessage> prior = messageRepository.findBySessionIdOrderByCreatedAtDesc(
                session.getId(), PageRequest.of(0, Math.max(0, config.getMaxHistoryMessages())));
        Collections.reverse(prior);
        List<ChatTurn> history = new ArrayList<>();
        for (ChatMessage message : prior) {
            if (history.size() >= config.getMaxHistoryMessages()) {
                break;
            }
            String content = message.getContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            if (content.length() > 900) {
                content = content.substring(0, 900);
            }
            history.add(new ChatTurn(message.getRole().name().toLowerCase(), content));
        }

        ChatMessage userMessage = new ChatMessage();
        userMessage.setTenantId(tenantId);
        userMessage.setSessionId(session.getId());
        userMessage.setRole(MessageRole.USER);
        userMessage.setContent(request.message().strip());
        messageRepository.save(userMessage);

        session.touch();
        sessionRepository.save(session);

        UUID assistantMessageId = UUID.randomUUID();
        return new PreparedChat(session.getId(), assistantMessageId, visitorId, List.copyOf(history));
    }

    @Transactional
    public void saveAssistant(UUID sessionId, UUID messageId, String content,
                              List<SourceResponse> sources, int latencyMs) {
        ChatSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> ApiException.notFound("SESSION_NOT_FOUND", "会话不存在"));
        ChatMessage message = new ChatMessage();
        message.setId(messageId);
        message.setTenantId(TenantContext.require());
        message.setSessionId(sessionId);
        message.setRole(MessageRole.ASSISTANT);
        message.setContent(content);
        message.setLatencyMs(latencyMs);
        message.setSourcesJson(serializeSources(sources));
        messageRepository.save(message);
        session.touch();
        sessionRepository.save(session);
    }

    private java.util.Optional<ChatSession> findSession(String sessionId, String visitorId) {
        if (sessionId == null || sessionId.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            return sessionRepository.findByIdAndVisitorId(UUID.fromString(sessionId), visitorId);
        } catch (IllegalArgumentException e) {
            return java.util.Optional.empty();
        }
    }

    private String normalizeVisitor(String visitorId) {
        String candidate = visitorId == null ? "" : visitorId.replaceAll("[^A-Za-z0-9._:-]", "");
        if (candidate.length() < 8) {
            return "anon-" + UUID.randomUUID().toString().replace("-", "");
        }
        return candidate.length() > 80 ? candidate.substring(0, 80) : candidate;
    }

    private String serializeSources(List<SourceResponse> sources) {
        if (sources == null || sources.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(sources);
        } catch (Exception e) {
            return "[]";
        }
    }

    public record PreparedChat(
            UUID sessionId,
            UUID assistantMessageId,
            String visitorId,
            List<ChatTurn> history
    ) {
    }
}
