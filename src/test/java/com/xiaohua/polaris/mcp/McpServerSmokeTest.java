package com.xiaohua.polaris.mcp;

import java.time.Duration;
import java.util.Map;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 手动验收：用真实 MCP 客户端跨进程连接已启动的应用。
 * 默认跳过；先启动应用，再执行 MCP_SMOKE=true mvn -Dtest=McpServerSmokeTest test。
 */
@EnabledIfEnvironmentVariable(named = "MCP_SMOKE", matches = "true")
class McpServerSmokeTest {

    private static final String BASE_URL = System.getenv()
            .getOrDefault("MCP_SERVER_URL", "http://localhost:8103");

    @Test
    void listsAndCallsToolsOverStreamableHttp() {
        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(BASE_URL)
                .endpoint("/api/mcp")
                .jsonMapper(new JacksonMcpJsonMapper(JsonMapper.shared()))
                .build();

        try (McpSyncClient client = McpClient.sync(transport)
                .clientInfo(new McpSchema.Implementation("polaris-smoke", "0.0.1"))
                .requestTimeout(Duration.ofSeconds(20))
                .build()) {

            McpSchema.InitializeResult init = client.initialize();
            assertThat(init.serverInfo().name()).isEqualTo("polaris-mcp-server");

            var tools = client.listTools().tools();
            assertThat(tools).extracting(McpSchema.Tool::name)
                    .contains("getCurrentTime", "calculate");

            McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(
                    "calculate", Map.of("expression", "(12+3)*4")));
            assertThat(result.isError()).isFalse();
            assertThat(result.content()).anyMatch(content ->
                    content instanceof McpSchema.TextContent text && text.text().contains("60"));

            McpSchema.CallToolResult error = client.callTool(new McpSchema.CallToolRequest(
                    "calculate", Map.of("expression", "1/0")));
            assertThat(error.isError()).isTrue();
        }
    }
}
