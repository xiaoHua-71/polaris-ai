package com.xiaohua.polaris.observability;

import java.util.UUID;

import org.slf4j.MDC;

public final class TraceId {

    public static final String MDC_KEY = "traceId";

    private TraceId() {
    }

    public static String currentOrNull() {
        String traceId = MDC.get(MDC_KEY);
        return traceId == null || traceId.isBlank() ? null : traceId;
    }

    public static String currentOrNew() {
        String traceId = currentOrNull();
        return traceId == null ? UUID.randomUUID().toString() : traceId;
    }

    public static String currentOrDash() {
        String traceId = currentOrNull();
        return traceId == null ? "-" : traceId;
    }
}
