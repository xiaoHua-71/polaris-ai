package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.util.Map;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class UsageRecorderTests {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void recordsTokensLatencyAndCost() {
        UsageRecorder recorder = recorder();

        recorder.record(new UsageRecord("deepseek-chat", "c1", "SUCCESS", "stop",
                120, 1000, 500, 1500, null));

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
    }

    @Test
    void recordsErrorCounter() {
        UsageRecorder recorder = recorder();

        recorder.record(new UsageRecord("-", "c1", "ERROR", null,
                50, null, null, null, "UnauthorizedException"));

        assertThat(registry.get("polaris.ai.errors")
                .tag("model", "-").tag("outcome", "ERROR")
                .tag("errorType", "UnauthorizedException")
                .counter().count()).isEqualTo(1);
    }

    private UsageRecorder recorder() {
        PricingProperties.ModelPrice price = new PricingProperties.ModelPrice();
        price.setInputPer1k(new BigDecimal("0.002"));
        price.setOutputPer1k(new BigDecimal("0.008"));
        PricingProperties pricing = new PricingProperties();
        pricing.setModels(Map.of("deepseek-chat", price));
        return new UsageRecorder(registry, pricing);
    }
}
