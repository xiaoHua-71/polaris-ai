package com.xiaohua.polaris.web;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FixedWindowRateLimiterTests {

    @Test
    void allowsLimitAndRejectsExtra() {
        var limiter = new FixedWindowRateLimiter(2, Duration.ofSeconds(60));

        assertThat(limiter.tryAcquire(1_000)).isTrue();
        assertThat(limiter.tryAcquire(1_001)).isTrue();
        assertThat(limiter.tryAcquire(1_002)).isFalse();
    }

    @Test
    void resetsAfterWindow() {
        var limiter = new FixedWindowRateLimiter(1, Duration.ofSeconds(60));

        assertThat(limiter.tryAcquire(1_000)).isTrue();
        assertThat(limiter.tryAcquire(59_999)).isFalse();
        assertThat(limiter.tryAcquire(61_000)).isTrue();
    }

    @Test
    void reportsExpiredAfterWindow() {
        var limiter = new FixedWindowRateLimiter(1, Duration.ofSeconds(60));

        assertThat(limiter.tryAcquire(70_000)).isTrue();
        assertThat(limiter.isExpired(129_999)).isFalse();
        assertThat(limiter.isExpired(130_000)).isTrue();
    }

    @Test
    void rejectsNonPositiveLimit() {
        assertThatThrownBy(() -> new FixedWindowRateLimiter(0, Duration.ofSeconds(60)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
