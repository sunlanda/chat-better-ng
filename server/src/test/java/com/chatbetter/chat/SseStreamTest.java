package com.chatbetter.chat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SseStreamTest {

    private ThreadPoolTaskScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("sse-test-");
        scheduler.initialize();
    }

    @AfterEach
    void tearDown() {
        scheduler.shutdown();
    }

    @Test
    void streamsEventsAndClosesAfterDone() {
        SseStream stream = new SseStream(new SseEmitter(10_000L), scheduler);

        assertThat(stream.isOpen()).isTrue();
        assertThat(stream.meta(UUID.randomUUID(), UUID.randomUUID())).isTrue();
        assertThat(stream.sources(List.of())).isTrue();
        assertThat(stream.delta("你好")).isTrue();
        assertThat(stream.done(UUID.randomUUID(), 42)).isTrue();

        assertThat(stream.isOpen()).isFalse();
        assertThat(stream.delta("迟到的内容")).isFalse();
    }

    @Test
    void errorEventClosesTheStream() {
        SseStream stream = new SseStream(new SseEmitter(10_000L), scheduler);

        stream.error("CHAT_FAILED", "模型暂时不可用");

        assertThat(stream.isOpen()).isFalse();
        assertThat(stream.delta("x")).isFalse();
    }

    @Test
    void completeIsIdempotent() {
        SseStream stream = new SseStream(new SseEmitter(10_000L), scheduler);

        stream.done(UUID.randomUUID(), 1);
        stream.complete();
        stream.complete();

        assertThat(stream.isOpen()).isFalse();
    }
}
