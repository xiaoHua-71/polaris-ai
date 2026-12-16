package com.xiaohua.polaris.tool;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.xiaohua.polaris.observability.ToolUsageRecorder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ObservedToolCallbackTests {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final Logger logger = (Logger) LoggerFactory.getLogger(ToolUsageRecorder.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level previousLevel;

    @BeforeEach
    void attachAppender() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    void recordsSuccessDurationAndResultSize() {
        ToolCallback delegate = mock(ToolCallback.class);
        ToolDefinition definition = definition("calculate");
        when(delegate.getToolDefinition()).thenReturn(definition);
        when(delegate.call("in")).thenReturn("12345");

        ObservedToolCallback callback = new ObservedToolCallback(delegate,
                new ToolUsageRecorder(registry));

        assertThat(callback.call("in")).isEqualTo("12345");
        assertThat(registry.get("polaris.ai.tool.duration")
                .tag("tool", "calculate").tag("outcome", "SUCCESS")
                .timer().count()).isEqualTo(1);
        assertThat(logs()).anyMatch(line -> line.contains("ai_tool")
                && line.contains("tool=calculate")
                && line.contains("outcome=SUCCESS")
                && line.contains("resultChars=5"));
    }

    @Test
    void recordsErrorAndRethrows() {
        ToolCallback delegate = mock(ToolCallback.class);
        ToolDefinition definition = definition("calculate");
        when(delegate.getToolDefinition()).thenReturn(definition);
        when(delegate.call("bad")).thenThrow(new IllegalArgumentException("boom"));

        ObservedToolCallback callback = new ObservedToolCallback(delegate,
                new ToolUsageRecorder(registry));

        assertThatThrownBy(() -> callback.call("bad"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("boom");
        assertThat(registry.get("polaris.ai.tool.duration")
                .tag("tool", "calculate").tag("outcome", "ERROR")
                .timer().count()).isEqualTo(1);
        assertThat(registry.get("polaris.ai.tool.errors")
                .tag("tool", "calculate").tag("errorType", "IllegalArgumentException")
                .counter().count()).isEqualTo(1);
    }

    private static ToolDefinition definition(String name) {
        ToolDefinition definition = mock(ToolDefinition.class);
        when(definition.name()).thenReturn(name);
        return definition;
    }

    private java.util.List<String> logs() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }
}
