package com.chatbetter.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Serializes all writes to one SseEmitter and runs a heartbeat so proxies do
 * not close idle streams. Completion can arrive from the worker, the scheduler,
 * or a container callback; every path goes through the same lock.
 */
public class SseStream {

    private static final Logger log = LoggerFactory.getLogger(SseStream.class);

    private final SseEmitter emitter;
    private final Object lock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ScheduledFuture<?> heartbeat;
    private volatile boolean completed = false;

    public SseStream(SseEmitter emitter, ThreadPoolTaskScheduler scheduler) {
        this.emitter = emitter;
        emitter.onCompletion(this::shutdown);
        emitter.onTimeout(() -> {
            shutdown();
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // already closed
            }
        });
        emitter.onError(error -> shutdown());
        this.heartbeat = scheduler.scheduleAtFixedRate(this::heartbeat, Duration.ofSeconds(15));
    }

    public boolean isOpen() {
        return !closed.get();
    }

    public boolean meta(UUID sessionId, UUID messageId) {
        return send("meta", Map.of("sessionId", sessionId.toString(), "messageId", messageId.toString()));
    }

    public boolean sources(List<SourceResponse> sources) {
        return send("sources", Map.of("sources", sources));
    }

    public boolean delta(String text) {
        return send("delta", Map.of("text", text));
    }

    public boolean done(UUID messageId, long elapsedMs) {
        boolean sent = send("done", Map.of("messageId", messageId.toString(), "elapsedMs", elapsedMs));
        complete();
        return sent;
    }

    public void error(String code, String message) {
        send("error", Map.of("code", code, "message", message));
        complete();
    }

    private boolean send(String event, Object payload) {
        synchronized (lock) {
            if (closed.get()) {
                return false;
            }
            try {
                emitter.send(SseEmitter.event()
                        .name(event)
                        .data(payload, MediaType.APPLICATION_JSON));
                return true;
            } catch (IOException | IllegalStateException e) {
                log.debug("SSE client disconnected while sending '{}': {}", event, e.getMessage());
                closeInternal();
                return false;
            }
        }
    }

    private void heartbeat() {
        synchronized (lock) {
            if (closed.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                closeInternal();
            }
        }
    }

    public void complete() {
        synchronized (lock) {
            if (completed) {
                return;
            }
            completed = true;
            closed.set(true);
            heartbeat.cancel(true);
            try {
                emitter.complete();
            } catch (Exception e) {
                log.debug("SSE complete failed: {}", e.getMessage());
            }
        }
    }

    private void closeInternal() {
        closed.set(true);
        heartbeat.cancel(true);
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // already closed
        }
    }

    private void shutdown() {
        closed.set(true);
        heartbeat.cancel(true);
    }
}
