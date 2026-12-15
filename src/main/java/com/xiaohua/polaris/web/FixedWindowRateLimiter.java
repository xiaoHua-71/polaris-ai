package com.xiaohua.polaris.web;

import java.time.Duration;

final class FixedWindowRateLimiter {

    private final int limit;
    private final long windowMillis;
    private long windowStart;
    private int count;

    FixedWindowRateLimiter(int limit, Duration window) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        this.limit = limit;
        this.windowMillis = window.toMillis();
    }

    synchronized boolean tryAcquire(long nowMillis) {
        if (nowMillis - windowStart >= windowMillis) {
            windowStart = nowMillis;
            count = 0;
        }
        if (count >= limit) {
            return false;
        }
        count++;
        return true;
    }

    synchronized boolean isExpired(long nowMillis) {
        return nowMillis - windowStart >= windowMillis;
    }
}
