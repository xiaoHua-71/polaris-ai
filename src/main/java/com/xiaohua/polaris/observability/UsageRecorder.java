package com.xiaohua.polaris.observability;

import java.math.BigDecimal;
import java.time.Duration;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class UsageRecorder {

    private static final Logger log = LoggerFactory.getLogger(UsageRecorder.class);

    private final MeterRegistry meterRegistry;
    private final PricingProperties pricing;

    public UsageRecorder(MeterRegistry meterRegistry, PricingProperties pricing) {
        this.meterRegistry = meterRegistry;
        this.pricing = pricing;
    }

    public void record(UsageRecord usage) {
        BigDecimal cost = pricing.estimate(usage.model(), usage.promptTokens(), usage.completionTokens());
        String currency = cost == null ? "-" : pricing.getCurrency();

        log.info("ai_usage model={} outcome={} latencyMs={} promptTokens={} completionTokens={} "
                        + "totalTokens={} cost={} currency={} conversationId={} finishReason={} errorType={}",
                text(usage.model()), text(usage.outcome()), usage.latencyMs(),
                text(usage.promptTokens()), text(usage.completionTokens()), text(usage.totalTokens()),
                cost == null ? "-" : cost.toPlainString(), currency,
                text(usage.conversationId()), text(usage.finishReason()), text(usage.errorType()));

        String model = text(usage.model());
        Timer.builder("polaris.ai.call.duration")
                .tag("model", model)
                .tag("outcome", text(usage.outcome()))
                .register(meterRegistry)
                .record(Duration.ofMillis(Math.max(0, usage.latencyMs())));

        incrementTokens(model, "prompt", usage.promptTokens());
        incrementTokens(model, "completion", usage.completionTokens());

        if (cost != null) {
            Counter.builder("polaris.ai.cost")
                    .tag("model", model)
                    .tag("currency", currency)
                    .register(meterRegistry)
                    .increment(cost.doubleValue());
        }
        if (!"SUCCESS".equals(usage.outcome())) {
            Counter.builder("polaris.ai.errors")
                    .tag("model", model)
                    .tag("outcome", text(usage.outcome()))
                    .tag("errorType", text(usage.errorType()))
                    .register(meterRegistry)
                    .increment();
        }
    }

    private void incrementTokens(String model, String type, Integer tokens) {
        if (tokens == null || tokens <= 0) {
            return;
        }
        Counter.builder("polaris.ai.tokens")
                .tag("model", model)
                .tag("type", type)
                .register(meterRegistry)
                .increment(tokens);
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? "-" : value.toString();
    }
}
