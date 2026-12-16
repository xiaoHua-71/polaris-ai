package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.util.Map;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class UsageRecorderTests {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ConversationUsageRepository conversationUsageRepository = mock(ConversationUsageRepository.class);

    @Test
    void recordsTokensLatencyAndCost() {
        UsageRecorder recorder = recorder();

        recorder.record(new UsageRecord("deepseek-chat", "c1", "SUCCESS", "stop",
                120, 1000, 500, 1500, null, "trace-1"));

        assertThat(registry.get("polaris.ai.call.duration")
                .tag("model", "deepseek-chat").tag("outcome", "SUCCESS")
                .timer().count()).isEqualTo(1);
        assertThat(registry.get("polaris.ai.tokens")
                .tag("model", "deepseek-chat").tag("type", "prompt")
                .counter().count()).isEqualTo(1000);
        assertThat(registry.get("polaris.ai.tokens")
                .tag("model", "deepseek-chat").tag("type", "completion")
                .counter().count()).isEqualTo(500);
        assertThat(registry.get("polaris.ai.cost")
                .tag("model", "deepseek-chat").tag("currency", "CNY")
                .counter().count()).isCloseTo(0.006, within(0.0000001));
        verify(conversationUsageRepository).add(eq("c1"), eq(1000L), eq(500L), eq(1500L),
                argThat(cost -> cost.compareTo(new BigDecimal("0.006")) == 0), eq("CNY"));
    }

    @Test
    void recordsErrorCounter() {
        UsageRecorder recorder = recorder();

        recorder.record(new UsageRecord("-", "c1", "ERROR", null,
                50, null, null, null, "UnauthorizedException", "trace-2"));

        assertThat(registry.get("polaris.ai.errors")
                .tag("model", "-").tag("outcome", "ERROR")
                .tag("errorType", "UnauthorizedException")
                .counter().count()).isEqualTo(1);
        verifyNoInteractions(conversationUsageRepository);
    }

    @Test
    void skipsConversationUsageWithoutConversationId() {
        UsageRecorder recorder = recorder();

        recorder.record(new UsageRecord("deepseek-chat", "-", "SUCCESS", "stop",
                120, 100, 50, 150, null, "-"));

        verifyNoInteractions(conversationUsageRepository);
    }

    @Test
    void doesNotFailWhenConversationUsageWriteFails() {
        UsageRecorder recorder = recorder();
        doThrow(new IllegalStateException("db down")).when(conversationUsageRepository)
                .add(anyString(), anyLong(), anyLong(), anyLong(), any(BigDecimal.class), anyString());

        assertThatCode(() -> recorder.record(new UsageRecord("deepseek-chat", "c1", "SUCCESS", "stop",
                120, 100, 50, 150, null, "trace-3")))
                .doesNotThrowAnyException();
    }

    private UsageRecorder recorder() {
        PricingProperties.ModelPrice price = new PricingProperties.ModelPrice();
        price.setInputPer1k(new BigDecimal("0.002"));
        price.setOutputPer1k(new BigDecimal("0.008"));
        PricingProperties pricing = new PricingProperties();
        pricing.setModels(Map.of("deepseek-chat", price));
        return new UsageRecorder(registry, pricing, conversationUsageRepository);
    }
}
