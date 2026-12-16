package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ConversationUsage(
        String conversationId,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        BigDecimal cost,
        String currency,
        int callCount,
        LocalDateTime updatedAt) {
}
