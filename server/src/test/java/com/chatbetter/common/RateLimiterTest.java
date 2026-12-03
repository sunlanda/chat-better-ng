package com.chatbetter.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    @Test
    void allowsBurstThenRejectsUntilRefill() {
        RateLimiter limiter = new RateLimiter();
        int allowed = 0;
        for (int i = 0; i < 20; i++) {
            if (limiter.allow("chat:tenant-a:1.2.3.4", 10, 5)) {
                allowed++;
            }
        }
        assertThat(allowed).isEqualTo(5);
    }

    @Test
    void refillsTokensOverTime() throws InterruptedException {
        RateLimiter limiter = new RateLimiter();
        assertThat(limiter.allow("key", 60_000, 1)).isTrue();
        assertThat(limiter.allow("key", 60_000, 1)).isFalse();

        Thread.sleep(120);
        assertThat(limiter.allow("key", 60_000, 1)).isTrue();
    }

    @Test
    void keepsIndependentBucketsPerKey() {
        RateLimiter limiter = new RateLimiter();
        assertThat(limiter.allow("tenant-a:1", 1, 1)).isTrue();
        assertThat(limiter.allow("tenant-a:1", 1, 1)).isFalse();
        assertThat(limiter.allow("tenant-b:1", 1, 1)).isTrue();
        assertThat(limiter.allow("tenant-a:2", 1, 1)).isTrue();
    }

    @Test
    void neverExceedsCapacityWhenIdle() throws InterruptedException {
        RateLimiter limiter = new RateLimiter();
        Thread.sleep(80);
        assertThat(limiter.allow("idle", 600, 2)).isTrue();
        assertThat(limiter.allow("idle", 600, 2)).isTrue();
        assertThat(limiter.allow("idle", 600, 2)).isFalse();
    }
}
