package com.xiaohua.polaris.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.xiaohua.polaris.observability.TraceId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 共享密钥鉴权。配置 polaris.auth.api-key 后，/chat、/rag、/mcp、/usage、/actuator 需要携带
 * {@code X-API-Key}（或 {@code Authorization: Bearer}）；/actuator/health 保持公开。
 * 未配置时关闭，仅建议本机开发使用。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyFilter.class);

    static final String HEADER = "X-API-Key";

    private final byte[] expectedKey;

    public ApiKeyFilter(@Value("${polaris.auth.api-key:}") String apiKey) {
        this.expectedKey = apiKey == null ? new byte[0] : apiKey.trim().getBytes(StandardCharsets.UTF_8);
        if (expectedKey.length == 0) {
            log.warn("未配置 polaris.auth.api-key，鉴权关闭（仅建议本机开发使用）");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (expectedKey.length == 0) {
            return true;
        }
        return !isProtected(request.getServletPath());
    }

    private static boolean isProtected(String path) {
        if (path.equals("/actuator/health") || path.startsWith("/actuator/health/")) {
            return false;
        }
        return path.startsWith("/chat") || path.startsWith("/rag") || path.startsWith("/mcp")
                || path.startsWith("/usage") || path.startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String provided = extractKey(request);
        if (provided == null || !matches(provided)) {
            String traceId = TraceId.currentOrNew();
            log.warn("鉴权失败 traceId={} path={}", traceId, request.getRequestURI());
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"缺少或错误的 API key\","
                    + "\"traceId\":\"" + traceId + "\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static String extractKey(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (StringUtils.hasText(header)) {
            return header.trim();
        }
        String authorization = request.getHeader("Authorization");
        if (StringUtils.hasText(authorization)
                && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorization.substring(7).trim();
        }
        return null;
    }

    private boolean matches(String provided) {
        return MessageDigest.isEqual(expectedKey, provided.getBytes(StandardCharsets.UTF_8));
    }
}
