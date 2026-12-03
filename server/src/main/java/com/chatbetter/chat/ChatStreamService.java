package com.chatbetter.chat;

import com.chatbetter.ai.ChatTurn;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamService.class);

    private final ChatPersistenceService persistence;
    private final RetrievalService retrievalService;
    private final RagService ragService;
    private final ThreadPoolTaskExecutor chatExecutor;

    public ChatStreamService(ChatPersistenceService persistence,
                             RetrievalService retrievalService,
                             RagService ragService,
                             @Qualifier("chatExecutor") ThreadPoolTaskExecutor chatExecutor) {
        this.persistence = persistence;
        this.retrievalService = retrievalService;
        this.ragService = ragService;
        this.chatExecutor = chatExecutor;
    }

    public void start(Tenant tenant, ChatRequest request, SseStream stream) {
        chatExecutor.execute(() -> stream(tenant, request, stream));
    }

    private void stream(Tenant tenant, ChatRequest request, SseStream stream) {
        TenantContext.set(tenant.getId());
        long started = System.currentTimeMillis();
        try {
            ChatPersistenceService.PreparedChat prepared = persistence.prepare(tenant, request);
            if (!stream.meta(prepared.sessionId(), prepared.assistantMessageId())) {
                throw new ClientDisconnectedException();
            }
            String query = ChatService.buildRetrievalQuery(request.message(), prepared.history());
            List<RetrievedChunk> chunks = retrievalService.retrieve(tenant.getId(), query);
            List<SourceResponse> sources = chunks.stream().map(RetrievedChunk::toSource).toList();
            if (!stream.sources(sources)) {
                throw new ClientDisconnectedException();
            }
            String answer = ragService.generate(request.message().strip(), prepared.history(), chunks, delta -> {
                if (!stream.delta(delta)) {
                    throw new ClientDisconnectedException();
                }
            });
            int latency = (int) (System.currentTimeMillis() - started);
            persistence.saveAssistant(prepared.sessionId(), prepared.assistantMessageId(), answer, sources, latency);
            stream.done(prepared.assistantMessageId(), latency);
        } catch (ClientDisconnectedException e) {
            log.debug("SSE client disconnected for tenant {}", tenant.getId());
        } catch (Exception e) {
            log.error("Streaming chat failed for tenant {}", tenant.getId(), e);
            stream.error("CHAT_FAILED", "抱歉，客服暂时无法回答，请稍后重试。");
        } finally {
            TenantContext.clear();
        }
    }

    private static final class ClientDisconnectedException extends RuntimeException {
    }
}
