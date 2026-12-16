package com.xiaohua.polaris.observability;

public record UsageRecord(
        String model,
        String conversationId,
        String outcome,
        String finishReason,
        long latencyMs,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        String errorType,
        String traceId) {
}
