# Polaris AI

![Java](https://img.shields.io/badge/Java-21-blue)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.2-6DB33F)
![Spring AI](https://img.shields.io/badge/Spring%20AI-2.0.2-6DB33F)
![Model](https://img.shields.io/badge/Model-DeepSeek-4D6BFE)

**一个能真正跑起来的 Spring AI 全链路实战工程。**

北极星（Polaris）从一条最小对话开始，逐个打通「对话 → 记忆 → 流式输出 → 结构化输出 → 工具调用 → RAG → MCP」。每一站都留下可执行的验证命令、实测结论和踩坑记录——它不是 API 文档的搬运，而是一份回答「Spring AI 在真实工程里到底怎么写、坑在哪」的实践笔记。

- **完整链路**：ChatClient、Advisor、Memory、Tool Calling 串成一条线，不是孤立 demo
- **可复现**：每个里程碑都有验证记录，照着 README 就能在本机跑通
- **可对照**：与 LangChain4j 项目 star-knowledge-assistant 同题实现，看清两个框架的取舍
- **诚实边界**：单机实验项目，不追求生产可用；没实测过的结论一律标注「待验证」

目前已走完 M0–M9：后端 M0–M8 是 Spring AI 全链路，M9 是独立前端仓库 `dev/polaris-ai-front` 的最小演示页面（含 MCP 协议控制台）。如果你正在做 Spring AI 选型，或想找一个从 0 到 1 的 LLM 应用参考实现，可以从这里开始。

## 技术栈

| 组件 | 版本 |
|---|---|
| JDK | 21 |
| Spring Boot | 4.1.2 |
| Spring AI | 2.0.2（OpenAI starter 已启用，OpenAI 兼容协议接入 DeepSeek） |
| 模型服务 | DeepSeek 官方，默认 `deepseek-chat` |
| 嵌入模型 | 本地 ONNX `bge-small-zh-v1.5`（512 维，不调用远程 embedding API） |
| MCP | 服务端（streamable HTTP，`/api/mcp`），暴露只读工具 |
| 观测 | Actuator + Micrometer，`ai_usage` / `ai_tool` / `ai_retry` 日志，traceId 贯穿，统一错误体 |
| 数据库 | MySQL 8（多轮记忆，库 `polaris_ai`，表 `chat_message`） |
| 前端演示 | React 19 + Vite 8 + Ant Design 6（独立仓库 `dev/polaris-ai-front`） |
| 构建 | Maven |

## 启动

本机默认 JDK 是 11，需要先切换；同时确保 DeepSeek key 和 MySQL 密码在当前 shell 可见：

```bash
# 首次运行：建库建表（可重复执行）
mysql -u root -p < sql/schema.sql

# 首次运行：下载本地嵌入模型（约 91 MB，放在 gitignore 的 models/ 下）
mkdir -p models/bge-small-zh-v1.5
curl -L -o models/bge-small-zh-v1.5/model.onnx \
  "https://hf-mirror.com/Xenova/bge-small-zh-v1.5/resolve/main/onnx/model.onnx"
curl -L -o models/bge-small-zh-v1.5/tokenizer.json \
  "https://hf-mirror.com/Xenova/bge-small-zh-v1.5/resolve/main/tokenizer.json"

export JAVA_HOME=/e/Java/jdk-21.0.5
export DEEPSEEK_API_KEY=<your-key>
export MYSQL_PASSWORD=<your-mysql-password>
# 可选：设置后 /chat、/rag、/mcp、/actuator 需请求头 X-API-Key: <key>（/actuator/health 除外）；留空则关闭鉴权（仅本机开发）
# export POLARIS_API_KEY=<optional-key>
mvn spring-boot:run
```

> 除对话模型外，RAG 的嵌入模型在本地进程内运行，不产生 embedding API 费用。模型文件缺失时应用会在启动阶段失败并提示路径。

服务端口 `8103`，上下文路径 `/api`。MySQL 地址、库名、用户名可分别用 `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USERNAME` 覆盖，默认 `localhost:3306/polaris_ai`、`root`。

> M8 起**缺 `DEEPSEEK_API_KEY` 会直接启动失败**；MySQL 不可用也会启动失败（M2 起）。错误 key / 错误 model 在第一次调用时返回可区分的 502 错误。
>
> 鉴权与留存：设置 `POLARIS_API_KEY` 后 `/chat`、`/rag`、`/mcp`、`/usage`、`/actuator` 需 `X-API-Key`（或 Bearer），`/actuator/health` 保持开放；会话记忆默认 7 天未活动即清理（`CHAT_MEMORY_TTL_HOURS` 可调）。详见 [docs/51-鉴权与记忆留存](docs/51-鉴权与记忆留存.md)、[docs/52-部署前安全加固](docs/52-部署前安全加固.md)。

## 接口

```bash
# 连通性
curl http://localhost:8103/api/hello
# {"app":"polaris-ai","message":"Hello, Polaris!"}

# 同步对话（多轮记忆，按 conversationId 隔离）
curl -X POST http://localhost:8103/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"用一句话介绍你自己","conversationId":"11111111-1111-1111-1111-111111111111"}'
# {"content":"..."}

# 流式对话（SSE：delta / done / error；error 事件为 {code,message,traceId}）
curl -N -X POST http://localhost:8103/api/chat/stream \
  -H 'Content-Type: application/json' \
  -d '{"message":"用一句话介绍你自己","conversationId":"11111111-1111-1111-1111-111111111111"}'
# event:delta
# data:{"content":"我"}

# 结构化抽取（无记忆；解析失败或未抽到字段 → 422）
curl -X POST http://localhost:8103/api/chat/extract \
  -H 'Content-Type: application/json' \
  -d '{"message":"Zhang San is 30 and works in Hangzhou as a backend engineer."}'
# {"name":"Zhang San","age":30,"city":"Hangzhou","occupation":"backend engineer"}

# 带工具的对话（模型自主调用 getCurrentTime / calculate）
curl -X POST http://localhost:8103/api/chat/tools \
  -H 'Content-Type: application/json' \
  -d '{"message":"What time is it in Shanghai? Also calculate (12+3)*4.","conversationId":"22222222-2222-2222-2222-222222222222"}'
# {"content":"..."}

# RAG 检索问答（本地嵌入 + DeepSeek 生成，返回 sources）
curl -X POST http://localhost:8103/api/rag/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"RAG 的 topK 默认是多少？"}'
# {"content":"4","sources":[{"source":"polaris-rag.md",...}]}
```

错误响应（M8 起统一）：

```json
{"code":"MODEL_AUTH_FAILED","message":"模型鉴权失败，请检查 DEEPSEEK_API_KEY 是否有效","traceId":"..."}
```

可观测性：

```bash
curl http://localhost:8103/api/actuator/health
# 配置了 POLARIS_API_KEY 时，metrics 需带 -H "X-API-Key: $POLARIS_API_KEY"
curl http://localhost:8103/api/actuator/metrics/polaris.ai.tokens
curl http://localhost:8103/api/actuator/metrics/polaris.ai.cost
curl http://localhost:8103/api/actuator/metrics/polaris.ai.tool.duration
curl http://localhost:8103/api/actuator/metrics/polaris.ai.http.retries

# 会话累计用量与估算成本（需先执行最新 sql/schema.sql 建 conversation_usage 表）
curl http://localhost:8103/api/usage/conversation/11111111-1111-1111-1111-111111111111
# {"conversationId":"...","promptTokens":28,"completionTokens":1,"totalTokens":29,"cost":0.000030,"currency":"CNY","callCount":1,"updatedAt":"..."}
```

每次模型调用会输出一行 `ai_usage ...` 日志，包含模型、耗时、prompt/completion tokens、估算成本与 traceId；工具调用输出 `ai_tool`，SDK 重试输出 `ai_retry`。每次请求响应头带 `X-Trace-Id`，控制台日志每行带同名 correlation 段。会话累计用量/成本通过 `GET /api/usage/conversation/{conversationId}` 查询。本地限流默认 120 次/分钟（按客户端 IP 分桶），可用 `RATE_LIMIT_RPM` 覆盖。

MCP 服务端不走普通 REST curl；应用启动后端点位于 `/api/mcp`（streamable HTTP），只暴露显式清单 `MCP_EXPOSED_GROUPS`（默认 `time,calc`）中的工具（`getCurrentTime` / `calculate`）。用真实的 MCP SDK 客户端验收：

```bash
MCP_SMOKE=true JAVA_HOME=/e/Java/jdk-21.0.5 mvn -Dtest=McpServerSmokeTest test
```

同一 `conversationId` 连续请求即可多轮对话；换 ID 即新会话。两个接口共享同一套记忆。

中文请求体建议先写入 UTF-8 文件，再用 `curl --data-binary @文件`，避免 Windows 终端编码问题。

## 文档

- [docs/00-索引与阅读顺序](docs/00-索引与阅读顺序.md) —— 先读这篇
- [docs/03-路线图与里程碑](docs/03-路线图与里程碑.md) —— M0–M8 计划
- [docs/05-当前实现与验证](docs/05-当前实现与验证.md) —— 已经有什么、验证到什么程度
- [docs/06-风险与待验证](docs/06-风险与待验证.md) —— 实测事实与待验证项
- [docs/20-RAG-概述](docs/20-RAG-概述.md) —— M6：本地嵌入、切片、检索与评估
- [docs/21-RAG重排](docs/21-RAG重排.md) —— RAG 重排：批推理、阈值与重排分下限
- [docs/40-前端演示](docs/40-前端演示.md) —— M9：独立前端演示页面与 MCP 协议控制台
- [docs/30-MCP-客户端与服务端](docs/30-MCP-客户端与服务端.md) —— M7：MCP 服务端与客户端验收
- [docs/50-可观测性与工程化](docs/50-可观测性与工程化.md) —— M8：统一错误、成本、指标、限流
- [docs/51-鉴权与记忆留存](docs/51-鉴权与记忆留存.md) —— 加固：API Key、TTL 清理、MCP 限流
- [docs/52-部署前安全加固](docs/52-部署前安全加固.md) —— 加固：流式错误脱敏、Actuator 鉴权、按 IP 限流、MCP 显式暴露
- [docs/53-可观测性增强](docs/53-可观测性增强.md) —— 增强：工具级观测、重试统计、会话成本汇总、traceId 贯穿

## 目录

```
dev/polaris-ai
├── docs/                          # 设计文档与路线图
├── sql/                           # 建库建表脚本
├── pom.xml
└── src
    ├── main
    │   ├── java/com/xiaohua/polaris
    │   │   ├── PolarisApplication.java
    │   │   ├── chat/              # 对话 / 流式 / 结构化抽取接口
    │   │   ├── tool/              # 只读工具、工具分组与观测/截断包装
    │   │   ├── config/            # ChatClient / 工具 / MCP 装配与启动校验
    │   │   ├── memory/            # MySQL 记忆仓库与 TTL 清理
    │   │   ├── rag/               # 本地嵌入、检索与重排
    │   │   ├── observability/     # Advisor、用量/成本/工具/重试指标、会话用量、traceId
    │   │   ├── web/               # API Key 鉴权、限流、统一错误、TraceIdFilter
    │   │   └── controller/        # Hello
    │   └── resources
    │       ├── application.yml
    │       └── prompts/           # 提示词模板（ST 语法）
    └── test/java/com/xiaohua/polaris  # 单测 + MCP 冒烟（默认跳过）
```

## 当前状态

- ✅ M0 项目骨架
- ✅ M1 最小对话闭环（DeepSeek）
- ✅ M2 多轮对话与记忆（MySQL 持久化，2026-11-07 验证通过）
- ✅ M3 流式输出（SSE，2026-11-07 验证通过）
- ✅ M4 结构化输出与提示词（2026-11-16 验证通过）
- ✅ M5 工具调用（2026-11-16 验证通过）
- ✅ M6 RAG 基础链路（2026-11-25：本地嵌入 + 检索问答，Hit@4 10/10）
- ✅ M7 MCP 服务端（2026-11-27：streamable HTTP，跨进程工具调用验收通过）
- ✅ M8 可观测性与工程化（2026-11-30：统一错误、启动校验、成本指标、限流）
- ✅ M9 前端演示（独立仓库 `dev/polaris-ai-front`：React 最小页面 + MCP 协议控制台）
- ✅ 部署前安全加固（2026-12-16：API Key 鉴权、记忆 TTL、流式错误脱敏、Actuator 鉴权、按 IP 限流、MCP 显式暴露）
- ✅ 可观测性增强（2026-12-16：工具级观测、HTTP 重试统计、按会话成本汇总、traceId 贯穿）

完整计划见 [docs/03-路线图与里程碑](docs/03-路线图与里程碑.md)。
