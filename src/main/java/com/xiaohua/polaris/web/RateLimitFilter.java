package com.xiaohua.polaris.web;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

import com.xiaohua.polaris.observability.TraceId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
@ConditionalOnProperty(name = "polaris.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int PRUNE_THRESHOLD = 1024;

    private final ConcurrentHashMap<String, FixedWindowRateLimiter> limiters = new ConcurrentHashMap<>();
    private final int requestsPerMinute;

    public RateLimitFilter(
            @Value("${polaris.rate-limit.requests-per-minute:120}") int requestsPerMinute) {
        this.requestsPerMinute = Math.max(1, requestsPerMinute);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return !(path.startsWith("/chat") || path.startsWith("/rag") || path.startsWith("/mcp"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!tryAcquire(clientKey(request), System.currentTimeMillis())) {
            String traceId = TraceId.currentOrNew();
            log.warn("本地限流触发 traceId={} client={} path={} limitPerMinute={}",
                    traceId, clientKey(request), request.getRequestURI(), requestsPerMinute);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"请求过于频繁，请稍后重试\","
                    + "\"traceId\":\"" + traceId + "\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean tryAcquire(String client, long nowMillis) {
        FixedWindowRateLimiter limiter = limiters.computeIfAbsent(client,
                key -> new FixedWindowRateLimiter(requestsPerMinute, WINDOW));
        boolean acquired = limiter.tryAcquire(nowMillis);
        if (limiters.size() > PRUNE_THRESHOLD) {
            limiters.entrySet().removeIf(entry -> entry.getValue().isExpired(nowMillis));
        }
        return acquired;
    }

    private static String clientKey(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return StringUtils.hasText(remoteAddr) ? remoteAddr : "unknown";
    }
}
