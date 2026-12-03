package com.chatbetter.tenant;

import com.chatbetter.chat.ChatRequest;
import com.chatbetter.chat.ChatResponse;
import com.chatbetter.chat.ChatService;
import com.chatbetter.chat.ChatStreamService;
import com.chatbetter.chat.SseStream;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/public/embed/{publicKey}")
public class PublicWidgetController {

    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final TenantService tenantService;
    private final ChatService chatService;
    private final ChatStreamService chatStreamService;
    private final ThreadPoolTaskScheduler heartbeatScheduler;

    public PublicWidgetController(TenantService tenantService,
                                  ChatService chatService,
                                  ChatStreamService chatStreamService,
                                  ThreadPoolTaskScheduler heartbeatScheduler) {
        this.tenantService = tenantService;
        this.chatService = chatService;
        this.chatStreamService = chatStreamService;
        this.heartbeatScheduler = heartbeatScheduler;
    }

    @GetMapping("/config")
    public ResponseEntity<TenantService.PublicWidgetConfig> config(@PathVariable String publicKey) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(60, TimeUnit.SECONDS).cachePublic())
                .body(tenantService.publicConfig(publicKey));
    }

    @PostMapping("/chat")
    public ChatResponse chat(@PathVariable String publicKey, @Valid @RequestBody ChatRequest request) {
        Tenant tenant = tenantService.requireActiveTenant(publicKey);
        return chatService.chat(tenant, request);
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String publicKey,
                             @Valid @RequestBody ChatRequest request,
                             HttpServletResponse response) {
        Tenant tenant = tenantService.requireActiveTenant(publicKey);
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Connection", "keep-alive");

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        SseStream stream = new SseStream(emitter, heartbeatScheduler);
        try {
            chatStreamService.start(tenant, request, stream);
        } catch (TaskRejectedException e) {
            stream.error("SERVER_BUSY", "服务繁忙，请稍后再试");
        } catch (Exception e) {
            stream.error("CHAT_FAILED", "客服暂时无法回答，请稍后重试");
        }
        return emitter;
    }
}
