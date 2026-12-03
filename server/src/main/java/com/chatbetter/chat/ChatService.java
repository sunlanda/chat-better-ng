package com.chatbetter.chat;

import com.chatbetter.ai.ChatTurn;
import com.chatbetter.common.ApiException;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatPersistenceService persistence;
    private final RetrievalService retrievalService;
    private final RagService ragService;

    public ChatService(ChatPersistenceService persistence,
                       RetrievalService retrievalService,
                       RagService ragService) {
        this.persistence = persistence;
        this.retrievalService = retrievalService;
        this.ragService = ragService;
    }

    public ChatResponse chat(Tenant tenant, ChatRequest request) {
        UUID previous = TenantContext.get();
        TenantContext.set(tenant.getId());
        try {
            long started = System.currentTimeMillis();
            ChatPersistenceService.PreparedChat prepared = persistence.prepare(tenant, request);
            String query = buildRetrievalQuery(request.message(), prepared.history());
            List<RetrievedChunk> chunks = retrievalService.retrieve(tenant.getId(), query);
            List<SourceResponse> sources = chunks.stream().map(RetrievedChunk::toSource).toList();
            StringBuilder answer = new StringBuilder();
            ragService.generate(request.message().strip(), prepared.history(), chunks, answer::append);
            String text = answer.toString();
            int latency = (int) (System.currentTimeMillis() - started);
            persistence.saveAssistant(prepared.sessionId(), prepared.assistantMessageId(), text, sources, latency);
            return new ChatResponse(prepared.sessionId(), prepared.assistantMessageId(), text, sources);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Chat request failed", e);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CHAT_FAILED", "客服暂时无法回答，请稍后再试", e);
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    static String buildRetrievalQuery(String currentQuestion, List<ChatTurn> history) {
        if (history == null || history.isEmpty()) {
            return currentQuestion;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            ChatTurn turn = history.get(i);
            if ("user".equals(turn.role()) && turn.content() != null && !turn.content().isBlank()) {
                String previous = turn.content();
                if (previous.length() > 500) {
                    previous = previous.substring(0, 500);
                }
                String combined = previous + "\n" + currentQuestion;
                return combined.length() > 2_000 ? combined.substring(0, 2_000) : combined;
            }
        }
        return currentQuestion;
    }
}
