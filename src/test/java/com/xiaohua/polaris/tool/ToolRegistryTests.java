package com.xiaohua.polaris.tool;

import java.util.List;

import com.xiaohua.polaris.observability.ToolUsageRecorder;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolRegistryTests {

    private static AnnotationConfigApplicationContext context;
    private static ToolRegistry registry;

    @BeforeAll
    static void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(MeterRegistry.class, SimpleMeterRegistry::new);
        context.register(ToolRegistry.class, TimeTools.class, CalculatorTools.class, FakeTools.class,
                ToolUsageRecorder.class);
        context.refresh();
        registry = context.getBean(ToolRegistry.class);
    }

    @AfterAll
    static void tearDown() {
        context.close();
    }

    @Test
    void loadsAllGroupsWhenNoGroupSelected() {
        assertThat(names(registry.callbacks(List.of())))
                .containsExactlyInAnyOrder("getCurrentTime", "calculate", "echo");
    }

    @Test
    void filtersByGroup() {
        assertThat(names(registry.callbacks(List.of("time")))).containsExactly("getCurrentTime");
        assertThat(names(registry.callbacks(List.of("time", "calc", "time"))))
                .containsExactly("getCurrentTime", "calculate");
    }

    @Test
    void unknownGroupFailsFast() {
        assertThatThrownBy(() -> registry.callbacks(List.of("nope")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nope");
    }

    @Test
    void wrapsEveryCallbackWithTruncation() {
        assertThat(registry.callbacks(List.of())).allMatch(callback -> callback instanceof TruncatingToolCallback);
    }

    @Test
    void recordsToolMetricsWhenCalled() {
        ToolCallback calculate = registry.callbacks(List.of("calc")).getFirst();

        assertThat(calculate.call("{\"expression\":\"(12+3)*4\"}")).isEqualTo("60");

        SimpleMeterRegistry meters = context.getBean(SimpleMeterRegistry.class);
        assertThat(meters.get("polaris.ai.tool.duration")
                .tag("tool", "calculate").tag("outcome", "SUCCESS")
                .timer().count()).isEqualTo(1);
    }

    private static List<String> names(List<ToolCallback> callbacks) {
        return callbacks.stream().map(callback -> callback.getToolDefinition().name()).toList();
    }

    @ToolGroup(group = "fake")
    static class FakeTools {

        @Tool(name = "echo", description = "回显文本")
        public String echo(String text) {
            return text;
        }
    }
}
