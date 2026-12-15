package com.xiaohua.polaris.config;

import java.util.List;

import io.modelcontextprotocol.server.McpServerFeatures;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import com.xiaohua.polaris.tool.CalculatorTools;
import com.xiaohua.polaris.tool.TimeTools;
import com.xiaohua.polaris.tool.ToolGroup;
import com.xiaohua.polaris.tool.ToolRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpToolConfigTests {

    private static AnnotationConfigApplicationContext context;
    private static ToolRegistry registry;

    @BeforeAll
    static void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(ToolRegistry.class, TimeTools.class, CalculatorTools.class, FakeTools.class);
        context.refresh();
        registry = context.getBean(ToolRegistry.class);
    }

    @AfterAll
    static void tearDown() {
        context.close();
    }

    @Test
    void exposesOnlyConfiguredGroups() {
        List<McpServerFeatures.SyncToolSpecification> specs =
                new McpToolConfig().mcpTools(registry, List.of("time"));

        assertThat(specs).extracting(spec -> spec.tool().name()).containsExactly("getCurrentTime");
    }

    @Test
    void exposesAllConfiguredGroups() {
        List<McpServerFeatures.SyncToolSpecification> specs =
                new McpToolConfig().mcpTools(registry, List.of("time", "calc"));

        assertThat(specs).extracting(spec -> spec.tool().name())
                .containsExactlyInAnyOrder("getCurrentTime", "calculate");
    }

    @Test
    void unknownGroupFailsFast() {
        assertThatThrownBy(() -> new McpToolConfig().mcpTools(registry, List.of("nope")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nope");
    }

    @ToolGroup(group = "fake")
    static class FakeTools {

        @Tool(name = "echo", description = "回显文本")
        public String echo(String text) {
            return text;
        }
    }
}
