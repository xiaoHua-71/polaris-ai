package com.xiaohua.polaris.observability;

import java.time.Duration;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ToolUsageRecorder {

    private static final Logger log = LoggerFactory.getLogger(ToolUsageRecorder.class);

    private final MeterRegistry meterRegistry;

    public ToolUsageRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void record(String tool, String outcome, long latencyMs, int resultChars, String errorType) {
        String toolTag = text(tool);
        String outcomeTag = text(outcome);
        log.info("ai_tool tool={} outcome={} latencyMs={} resultChars={} errorType={} traceId={}",
                toolTag, outcomeTag, latencyMs, resultChars, text(errorType), TraceId.currentOrDash());

        Timer.builder("polaris.ai.tool.duration")
                .tag("tool", toolTag)
                .tag("outcome", outcomeTag)
                .register(meterRegistry)
                .record(Duration.ofMillis(Math.max(0, latencyMs)));

        if (!"SUCCESS".equals(outcome)) {
            Counter.builder("polaris.ai.tool.errors")
                    .tag("tool", toolTag)
                    .tag("errorType", text(errorType))
                    .register(meterRegistry)
                    .increment();
        }
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? "-" : value.toString();
    }
}
