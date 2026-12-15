package com.xiaohua.polaris.config;

import java.util.List;

import io.modelcontextprotocol.server.McpServerFeatures;
import org.springframework.ai.mcp.McpToolUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.xiaohua.polaris.tool.ToolRegistry;

/**
 * MCP 工具显式暴露清单。配合 application.yml 关闭框架的自动转换
 * （tool-callback-converter）与 @McpTool 注解扫描，新增工具分组不会自动出现在 /mcp。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true", matchIfMissing = true)
public class McpToolConfig {

    @Bean
    List<McpServerFeatures.SyncToolSpecification> mcpTools(ToolRegistry toolRegistry,
            @Value("${polaris.mcp.exposed-groups:time,calc}") List<String> exposedGroups) {
        return McpToolUtils.toSyncToolSpecification(toolRegistry.callbacks(exposedGroups));
    }
}
