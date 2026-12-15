# MCP 客户端 / 服务端（M7）

> 版本前提：Spring AI 2.0.2 + Spring Boot 4.1.2 + JDK 21。
> 快照时间：2026-11-27。
> 状态：✅ 2026-11-27 服务端角色完成并验证；客户端角色未放进产品代码（验收用 MCP SDK 客户端）。

## ⓪ 先看懂几个词（零基础可读，已懂可跳过）

### MCP 是什么

**MCP（Model Context Protocol）** 是一套让「模型宿主」和「外部能力提供方」用统一协议通信的规范。它把 M5 那种「应用内部注册工具」扩展成跨进程、跨语言的工具调用：

- **MCP 服务端（server）**：对外声明自己有哪些工具 / 资源 / 提示词；
- **MCP 客户端（client）**：连接服务端，拉取工具列表，按需调用；
- **宿主（host）**：通常是聊天应用或 Agent，把 MCP 客户端拉到的工具交给模型。

通信内容走 JSON-RPC。

### 三种能力

| 能力 | 方向 | 本项目 M7 |
|---|---|---|
| tools | 客户端调用服务端函数 | ✅ 只做这一种 |
| resources | 客户端读取服务端数据 | ❌ 不做 |
| prompts | 服务端提供提示词模板 | ❌ 不做 |

### 传输方式

| 方式 | 形态 | 适用 |
|---|---|---|
| stdio | 客户端拉起子进程，通过标准输入输出通信 | 本机命令行工具 |
| SSE | HTTP 长连接，服务端推事件 | 旧版 HTTP 传输，MCP 服务端属性里已标记 deprecated |
| **streamable HTTP** | 普通 HTTP 请求 + 可选流式响应 | **当前标准，本项目选这个** |

## ① 这个模块治的是哪类病

M5 的工具只属于 Polaris 自己：模型在 `/chat/tools` 里调用，外部程序无法复用。MCP 要解决的是：

- **能力复用**：Polaris 的时间 / 计算工具能被其他 MCP 宿主直接调用，不用复制代码；
- **协议统一**：不同语言、不同框架的宿主用同一套 JSON-RPC 发现和调用工具；
- **边界清晰**：服务端只声明能力，执行仍在自己的进程里，参数与副作用可控；
- **易替换**：以后可以反过来接入外部 MCP 服务端，把别人的工具交给模型。

本模块的**边界**：

- 只做 **tools**，不做 resources / prompts；
- 只做**只读工具**，不引入写操作与人工确认；
- 不解决鉴权、多租户、审计、限流；
- M7 产品代码只落地**服务端角色**；客户端角色用 MCP SDK 做验收（见 ③）。

典型失败模式：

1. **协议 / 传输不匹配**：客户端说 SSE，服务端只开 streamable HTTP，初始化直接失败。
2. **工具面意外扩大**：服务端自动暴露了未来新增的 `ToolCallbackProvider`，外部可用工具集不受控。
3. **schema 漂移**：工具参数改名或语义变化，外部客户端不感知，调用才报错。
4. **绕过内部护栏**：外部 MCP 直接调用工具，不经过 `ToolCallingAdvisor` 的轮次限制与记忆。
5. **错误不可诊断**：工具抛异常时，客户端只看到一段文本或超时。
6. **没有鉴权**：端口可达即可调用工具，不能暴露到不可信网络。

## ② Spring AI 2.0.2 官方怎么做

以下类名 / 默认值来自本地依赖 jar（2026-11-27 确认）。

### 服务端

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-mcp-server-webmvc</artifactId>
</dependency>
```

- 传递依赖：`spring-ai-mcp`、`spring-ai-mcp-annotations`、`mcp-spring-webmvc`；
- 底层 MCP Java SDK：`io.modelcontextprotocol.sdk:mcp-core:2.1.0`；
- WebMVC 服务端自动装配：
  - `McpServerStreamableHttpWebMvcAutoConfiguration`（默认协议）；
  - `McpServerSseWebMvcAutoConfiguration`（旧 SSE，已 deprecated）；
  - `McpServerStatelessWebMvcAutoConfiguration`（无状态变体）。
- **工具来源**：`ToolCallbackConverterAutoConfiguration` 默认会把容器里的 `ToolCallback` / `ToolCallbackProvider` 自动转成 MCP tools。本项目自 2026-12-15 起关闭该自动转换（`spring.ai.mcp.server.tool-callback-converter=false`）与 `@McpTool` 注解扫描，改由 `McpToolConfig` 按 `polaris.mcp.exposed-groups` 显式生成 `List<SyncToolSpecification>` Bean；`McpServerAutoConfiguration` 会收集该类型 Bean 注册工具。
- 关键配置（`McpServerProperties` / `McpServerStreamableHttpProperties`）：

| 配置 | 默认值 | 说明 |
|---|---|---|
| `spring.ai.mcp.server.enabled` | `true` | 引入 starter 后默认开启 |
| `spring.ai.mcp.server.name` | `mcp-server` | 服务端名，会出现在客户端初始化结果里 |
| `spring.ai.mcp.server.version` | — | 服务端版本 |
| `spring.ai.mcp.server.protocol` | `streamable` | 可选 `streamable` / `sse` / `stateless` |
| `spring.ai.mcp.server.type` | `sync` | 可选 `sync` / `async` |
| `spring.ai.mcp.server.streamable-http.mcp-endpoint` | `/mcp` | 相对 servlet context path |
| `spring.ai.mcp.server.sse-endpoint` | `/sse` | 旧 SSE，已 deprecated |
| `spring.ai.mcp.server.expose-mcp-client-tools` | `false` | 是否把下游 MCP 客户端的工具再次暴露 |
| `spring.ai.mcp.server.tool-callback-converter` | `true`（本项目显式设 `false`） | 是否把容器内 `ToolCallbackProvider` 自动转成 MCP tools |
| `spring.ai.mcp.server.annotation-scanner.enabled` | `true`（本项目显式设 `false`） | 是否扫描 `@McpTool` 等注解 |
| `polaris.mcp.exposed-groups` | `time,calc`（本项目新增） | MCP 显式暴露清单；`MCP_EXPOSED_GROUPS` 覆盖 |

### 客户端

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-mcp-client</artifactId>
</dependency>
```

- 传输基于 JDK `HttpClient`（`HttpClientStreamableHttpTransport`），**不引入 WebFlux**；
- 配置前缀 `spring.ai.mcp.client.*`：

| 配置 | 默认值 | 说明 |
|---|---|---|
| `spring.ai.mcp.client.enabled` | `true` | 关闭后不建任何 MCP 客户端 |
| `spring.ai.mcp.client.initialized` | `true` | 启动时立即 initialize；服务端不可用会启动失败 |
| `spring.ai.mcp.client.type` | `sync` | `sync` / `async` |
| `spring.ai.mcp.client.request-timeout` | `20s` | 请求超时 |
| `spring.ai.mcp.client.streamable-http.connections.<name>.url` | — | 服务端基地址 |
| `spring.ai.mcp.client.streamable-http.connections.<name>.endpoint` | `/mcp` | MCP 端点路径 |

- 工具回调：`McpToolCallbackAutoConfiguration` 生成 `SyncMcpToolCallbackProvider`（bean 名 `mcpToolCallbacks`），可交给 `ChatClient`。

## ③ 本项目为什么这么落地

| 决定 | 做法 | 备选 | 理由 |
|---|---|---|---|
| 角色 | **只做服务端**，把现有时间 / 计算工具暴露出去 | 同时做客户端；先做客户端 | 路线图允许「至少一种角色」；现有工具是可直接复用的资产，不依赖外部 MCP 服务。客户端角色等有具体外部服务端要接时再做 |
| 传输 | **streamable HTTP**（默认） | stdio；SSE | 项目是 Web 应用，复用 8103 端口与 `/api` 上下文；stdio 要拉子进程；SSE 在 2.0.2 服务端属性中已 deprecated |
| 工具来源 | `McpToolConfig` 按 `polaris.mcp.exposed-groups` 显式生成 `List<SyncToolSpecification>`；关闭自动转换与注解扫描 | 框架自动转换全部 `ToolCallbackProvider`；另写 `@McpTool` | 暴露面可控：新增工具分组不会被悄悄暴露；仍复用 `ToolRegistry` 与 `TruncatingToolCallback`，schema 不会漂移 |
| 鉴权 / 限流 | 共享 API Key + 按 IP 固定窗口（本进程） | 无鉴权 / OAuth / 网关层 | 2026-12-03 接入 `ApiKeyFilter`、`RateLimitFilter`；2026-12-15 MCP 暴露面显式化。详见 [51](51-鉴权与记忆留存.md)、[52](52-部署前安全加固.md) |
| 客户端 | 不放进产品代码 | 新增 `/chat/mcp` 与 MCP 客户端配置 | 同应用内客户端连自己会在启动顺序上打架；没有外部 MCP 服务端时，生产化的客户端没有真实消费场景 |
| 验收 | **测试 JVM 里用 MCP SDK 作为真实客户端** | curl 手写 JSON-RPC；MCP Inspector | SDK 客户端与标准客户端行为一致，能覆盖 initialize / tools/list / tools/call；`curl` 还要自己维护会话与 Accept 头 |

### 外部可用的工具

| MCP 工具名 | 参数 | 来源 |
|---|---|---|
| `getCurrentTime` | `zoneId`（可选，IANA 时区） | `TimeTools` |
| `calculate` | `expression`（算术表达式） | `CalculatorTools` |

工具 schema 由 `@Tool` / `@ToolParam` 生成，与 M5 完全一致。

## ④ 数据结构与流程

### 端点

服务端启用后：

- 完整路径：`POST /api/mcp`（`server.servlet.context-path=/api` + `/mcp`）；
- 协议：MCP streamable HTTP，JSON-RPC；
- 不新增数据库表，不经过记忆 Advisor。

### 调用流程

```
MCP 客户端（独立进程 / 测试 JVM）
  → POST /api/mcp  initialize
  ← 服务端信息 + capabilities
  → tools/list
  ← getCurrentTime、calculate 的 JSON Schema
  → tools/call { name:"calculate", arguments:{ expression:"(12+3)*4" } }
      → ToolCallbackProvider（ToolConfig）
      → TruncatingToolCallback（2000 字符上限）
      → CalculatorTools.calculate
  ← CallToolResult { content:[{type:"text", text:"60"}], isError:false }
```

### 配置

```yaml
spring:
  ai:
    mcp:
      server:
        enabled: ${MCP_SERVER_ENABLED:true}
        name: polaris-mcp-server
        version: 0.0.1
        protocol: streamable
        type: sync
        tool-callback-converter: false
        annotation-scanner:
          enabled: false
        instructions: "Polaris 只读工具：查询时间、计算算术表达式。"
        streamable-http:
          mcp-endpoint: /mcp

polaris:
  mcp:
    exposed-groups: ${MCP_EXPOSED_GROUPS:time,calc}
```

> 不添加 `spring-ai-starter-mcp-client`，产品代码里没有 MCP 客户端 Bean。

### 验收方式

`McpServerSmokeTest`（`MCP_SMOKE=true` 才执行）：

1. 启动应用（MCP 服务端随应用启动）；
2. 测试 JVM 用 `McpClient.sync(HttpClientStreamableHttpTransport)` 连接 `http://localhost:8103/api/mcp`；
3. `initialize()`，断言 `serverInfo.name = polaris-mcp-server`；
4. `listTools()`，断言包含 `getCurrentTime`、`calculate`；
5. `callTool(calculate, (12+3)*4)`，断言返回 `60`；
6. 非法参数（如 `1/0`）断言 `isError=true`，进程不崩。

## ⑤ 边界、已知限制、踩过的坑

### 没做什么

- 不做 MCP 客户端角色（不接外部 MCP 服务端，不新增 `/chat/mcp`）；
- 不做 resources / prompts；
- 不做调用审计（鉴权与限流已由 51/52 覆盖，工具调用明细不落盘）；
- 不做写操作工具与人工确认；
- 不做动态工具增删通知（`tool-change-notification` 未启用）；
- 不把 MCP 工具接入现有模型对话链路（`/chat/tools` 仍用本地工具）。

### 坑

1. **服务端默认开启，暴露面变大**
   - 现象：加完 starter 没写配置，`/api/mcp` 已可访问，且容器里所有 `ToolCallbackProvider`、`@McpTool` 都会被暴露。
   - 原因：`spring.ai.mcp.server.enabled` 默认 `true`，框架有自动转换与注解扫描两条隐式暴露通道。
   - 规避：显式配置 `name` / `version` / `protocol`；`tool-callback-converter=false` + `annotation-scanner.enabled=false`，只通过 `McpToolConfig` 与 `polaris.mcp.exposed-groups` 暴露；新增工具分组时显式决定是否加入清单。

2. **外部调用绕过内部护栏**
   - 现象：MCP 客户端可以无限次调用工具，`spring.ai.tools.limits` 不生效。
   - 原因：limits 在 `ToolCallingAdvisor` 的模型工具循环里，MCP 直连不经过它。
   - 规避：文档明确；对外部署前在传输层或工具包装层加限流。当前工具只读，风险可接受。

3. **SSE 已 deprecated**
   - 现象：按旧资料配 `protocol: sse` 仍能跑，但属性标记 deprecated。
   - 原因：MCP 规范迁移到 streamable HTTP。
   - 规避：统一用默认 `streamable`，客户端也要用 streamable 传输。

4. **context-path 使端点不是 `/mcp`**
   - 现象：客户端连 `http://localhost:8103/mcp` 404。
   - 原因：应用配置了 `server.servlet.context-path=/api`。
   - 规避：完整路径是 `/api/mcp`；客户端 `url + endpoint` 要拼对。

5. **工具 schema 是对外契约**
   - 现象：改参数名 / 删参数后，外部客户端调用失败。
   - 原因：MCP tools/list 返回的 JSON Schema 是外部依赖的接口。
   - 规避：把工具签名当 API 看待；破坏性变更要升 `spring.ai.mcp.server.version` 或保留旧工具名。

6. **MCP 客户端的初始化时机**
   - 现象：若在产品代码里让客户端连本应用自己，启动时 Tomcat 还没监听，initialize 失败导致应用起不来。
   - 原因：`spring.ai.mcp.client.initialized` 默认 `true`，客户端在上下文启动期连接。
   - 规避：M7 不把客户端放进产品；未来接外部服务端时，确保服务端先就绪，或关闭 `initialized` 后自行延迟初始化。

7. **启动日志里的两条 WARN**
   - 现象：`No tool methods found in the provided tool objects: []`，以及 `BeanPostProcessorChecker` 的 “not eligible for getting processed by all BeanPostProcessors”。
   - 原因：注解扫描器没有找到 `@McpTool`（本项目走 `ToolCallbackProvider`）；另一条来自框架内部 BeanPostProcessor 的装配顺序。
   - 规避：以 `Registered tools: 2` 为准；不要为了消警告去补 `@McpTool`，那会引入第二套工具来源。

### 待验证

| 问题 | 验证方法 | 结果 |
|---|---|---|
| 服务端能正确暴露现有两个工具 | SDK 客户端 `tools/list` | ✅ 2026-11-27，包含 `getCurrentTime`、`calculate` |
| streamable HTTP 跨进程调用成功 | SDK 客户端 `tools/call calculate` 返回 60 | ✅ 2026-11-27，`(12+3)*4` 返回含 `60`，`isError=false` |
| 工具异常时的 MCP 返回形态 | 调 `1/0`，记录 `isError` 与文本 | ✅ 2026-11-27，`isError=true` |
| 客户端初始化结果中的 server name / version | `initialize()` 断言 | ✅ name = `polaris-mcp-server` |
| 无鉴权时的暴露边界 | 本机验证；不做公网暴露 | ✅ 2026-12-03 已接入鉴权与限流；2026-12-15 显式暴露清单（见 [52](52-部署前安全加固.md)） |
| 与 `@McpTool` 注解扫描方式并存是否会重复暴露 | 当前不用注解，未验证 | ✅ 2026-12-15 已关闭注解扫描，不再并存 |

## ⑥ 验证记录（2026-11-27）

| 项目 | 结果 |
|---|---|
| `mvn test` | 通过；MCP 验收测试默认跳过 |
| 应用启动 | `Registered tools: 2`；启动耗时 9.795 s |
| MCP 客户端 | 测试 JVM 用 `McpClient.sync` 连接 `http://localhost:8103/api/mcp` |
| initialize | `serverInfo.name = polaris-mcp-server` |
| tools/list | `getCurrentTime`、`calculate` |
| tools/call | `calculate("(12+3)*4")` → 文本含 `60`，`isError=false` |
| 异常路径 | `calculate("1/0")` → `isError=true`，进程不崩 |
| 环境 | JDK 21.0.5、Spring Boot 4.1.2、Spring AI 2.0.2、MCP SDK 2.1.0、streamable HTTP |

> 验收未覆盖：真实第三方 MCP 客户端（如 MCP Inspector）、resources / prompts、客户端角色。

### 2026-12-15 · 暴露面显式化

| 项目 | 结果 |
|---|---|
| 自动转换 / 注解扫描 | 均已关闭，启动日志无 `No tool methods found` 警告 |
| 默认分组（8105） | `Registered tools: 2`；`MCP_SMOKE=true` 验收通过（`getCurrentTime`、`calculate`） |
| `MCP_EXPOSED_GROUPS=time`（8106） | `Registered tools: 1`；tools/list 只返回 `getCurrentTime` |
