# RAG 重排（M9 后增强）

> 五段式模块文档。给 M6 的单路向量检索加一层本地 cross-encoder 重排。

## 1. 治的是哪类病

单路向量召回的排序质量有限：embedding 相似 ≠ 语义相关，top-k 直接喂给模型容易把噪音塞进 prompt。重排（rerank）用 cross-encoder 对「查询 + 片段」逐对打分，在候选集上重新排序，通常比 bi-encoder 的向量相似度更准。代价是每个候选一次前向，比纯向量检索慢。

## 2. 官方做法与取舍

- **Spring AI 2.0.2 没有现成 rerank 抽象**：本仓库依赖里搜不到任何 `Rerank` 相关类，只有 embedding 的 `transformers` 支持。
- 备选一：接入 Cohere Rerank 等远程 API —— 付费且远程，不符合本项目「本地模型、少花钱」的策略，否决。
- 备选二：**自建本地 cross-encoder**（采用）。模型用 `BAAI/bge-reranker-base` 的 Xenova ONNX **量化**导出（中文可用，约 266MB）；`bge-reranker-v2-m3` 在 hf-mirror 没有该路径的量化文件，暂不用。
- 打分：cross-encoder 输出单 logit，`sigmoid` 归一化到 0..1；排序与截断只看相对大小。

## 3. 本项目怎么落地

- `rag/Reranker`：重排接口；`rag/CrossEncoderReranker`：ONNX Runtime 1.20 + DJL HuggingFaceTokenizer 0.36 实现。2026-12-08 起用 `batchEncode(PairList)` 一次编码全部候选，再把候选 padding 到同长做**一次** ONNX 前向，替代逐条推理。
- **默认关闭**（`polaris.rag.rerank.enabled=false`），避免没下载模型时启动失败；开启且模型文件缺失则在启动失败（与 embedding 缺失一致，不静默降级）。
- **RAG 链路重构**：从 `QuestionAnswerAdvisor`（内部把检索与 prompt 注入绑在一起）改为显式三步——`向量召回 candidate-k →（可选）重排 → 截 top-k → 拼上下文 → 生成`。原因：重排必须插在「检索」和「注入 prompt」之间，`QuestionAnswerAdvisor` 无法拦截。
- 重排开启时召回 `candidate-k`（默认 8）再重排取 `top-k`（默认 4）；关闭时直接取向量 `top-k`，行为与 M6 一致。

配置项：

| 配置 | 默认 | 说明 |
|---|---|---|
| `polaris.rag.rerank.enabled` | `false` | `RAG_RERANK_ENABLED` 覆盖 |
| `polaris.rag.rerank.model-uri` | `file:./models/bge-reranker-base/model_quantized.onnx` | 本地 ONNX |
| `polaris.rag.rerank.tokenizer-uri` | `file:./models/bge-reranker-base/tokenizer.json` | 本地 tokenizer |
| `polaris.rag.rerank.candidate-k` | `8` | 召回候选数 |
| `polaris.rag.rerank.max-length` | `512` | pair 编码截断长度 |
| `polaris.rag.rerank.min-score` | `0.1` | 重排分下限，低于该值的片段被丢弃；`<=0` 关闭。仅在开启重排时生效 |

## 4. 数据结构与流程

```
RagController.chat:
  found  = vectorStore.similaritySearch(topK = rerankEnabled ? candidateK : topK)
  chosen = reranker != null
             ? reranker.rerank(query, found, topK) 再丢弃 score < min-score 的片段
             : found[0..topK]
  prompt = 组装「资料[1..n] + 问题」
  answer = ragChatClient.prompt().user(prompt).call()
  return { content, sources(score = 重排分数) }
```

cross-encoder 批量打分：

```
encodings = tokenizer.batchEncode(PairList(query, passage...))   // 一次 JNI 调用
ids / mask / type 按 batch 内最长序列补齐到同长 [N, L]
logits    = onnxSession.run({input_ids, attention_mask, ...})    // 一次前向
scores[i] = sigmoid(logits[i][0])
```

> padding 到 batch 最长序列会让量化模型输出有约 1e-3 的数值漂移，排序不受影响。

## 5. 边界、已知限制、坑

- **只重排、不召回**：候选集里没有正确片段，重排也救不了；单路向量仍可能漏召回（混合检索/BM25 未做）。
- **延迟**：8 个候选实测「逐条 154.2ms vs 批量 118.3ms」（5 轮取最小值，本机 CPU + 量化模型），批量约省 23%；仍与 `candidate-k` 正相关，未做并发压测。
- **截断**：pair 编码 `max-length=512`，超长片段尾部被切，可能丢信息。
- **模型文件 ~266MB**：需单独下载，`models/` 已 gitignore，发布不带。
- **分数语义**：重排分是 cross-encoder 相关性，不是校准概率，用于排序、展示与 `min-score` 过滤；与旧向量 score 不可直接比较。
- **链路变更**：移除了 `QuestionAnswerAdvisor`，`sources` 的 `score` 在开启重排时是重排分、关闭时是向量相似度——两者口径不同。语料 `polaris-rag.md` 中关于 QA advisor 的描述已同步更新。
- **单实例、同步**：重排是同步阻塞；流式 RAG 仍不支持。

## 验证记录（2026-12-03）

模型 `bge-reranker-base` 量化版（266MB，Xenova ONNX）；后端 JDK 21、MySQL 8、本地 embedding + reranker。

| 项目 | 结果 |
|---|---|
| `mvn test`（重排默认关） | 通过，98 个测试，重排冒烟默认跳过 |
| `RAG_RERANK_SMOKE=true` 冒烟 | 通过；模型加载 inputs=[input_ids, attention_mask]；「topK 默认 4」相关句得分 > 「天气晴朗」无关句；rerank 取 top1 命中相关 |
| 启动（`RAG_RERANK_ENABLED=true`） | 日志「重排模型加载完成」，启动 ~11s |
| `/api/rag/chat`「RAG 的 topK 默认是多少？」 | 答「默认 topK 是 4」；source[0]=polaris-rag.md 检索与回答 分数 **0.9967**，其余 ~0.0009 |
| `/api/rag/chat`「向量库用的是什么存储？」 | 答「SimpleVectorStore，内存，启动重建」；source[0] 分数 0.998 |
| 未覆盖 | 重排对延迟的影响、candidate-k 不同取值的召回/排序对比、生成质量逐题评分 |

### 批量推理改造（2026-12-08）

| 项目 | 结果 |
|---|---|
| `mvn test`（重排默认关） | 通过，98 个测试，4 个冒烟跳过 |
| `RAG_RERANK_SMOKE=true` | 通过；8 个候选的批分数与逐条分数误差 <0.01，排序一致 |
| 耗时（8 候选，5 轮取最小） | 逐条 154.2ms → 批量 118.3ms（约 -23%） |
| 数值漂移 | 批/单条最大差约 0.003（量化 + padding），只影响展示分数，不影响排序 |
| 未覆盖 | `candidate-k` 变化下的延迟曲线、并发压测 |

> 与相似度阈值的关系：`0.35` 的向量阈值作用于候选召回，`min-score` 作用于重排后的分数。低于下限的片段不会进入 prompt；若全部被过滤，上下文为空，模型会回答「无法根据现有资料回答」。`min-score` 只在开启重排时生效。

### 重排分阈值校准（2026-12-09）

新增端到端评估 `RagRerankEvalSmokeTest`：本地 embedding 召回 `candidate-k=8`（向量阈值 0），再重排，打印 10 条域内 + 3 条域外问题的重排分。

| 项目 | 结果 |
|---|---|
| 域内期望片段重排分 | 0.3939 – 0.9993（最低为「RAG 使用什么向量库？」） |
| 域外最高重排分 | 0.0281（「如何用 Python 读取 Excel 文件？」） |
| 阈值 `min-score=0.1` | 清掉全部 3 条域外误召回，且不丢域内期望片段；测试断言 `minExpected > 0.1 > maxNegative` |
| 影响 | 过滤后 `sources` 可能少于 top-k，上下文变短、token 更省 |
| 复现 | `RAG_RERANK_SMOKE=true mvn -Dtest=RagRerankEvalSmokeTest test` |

## 怎么跑

```bash
# 下载模型（首次；约 266MB）
mkdir -p models/bge-reranker-base
curl -L -o models/bge-reranker-base/model_quantized.onnx \
  "https://hf-mirror.com/Xenova/bge-reranker-base/resolve/main/onnx/model_quantized.onnx"
curl -L -o models/bge-reranker-base/tokenizer.json \
  "https://hf-mirror.com/Xenova/bge-reranker-base/resolve/main/tokenizer.json"

# 开启重排启动
export RAG_RERANK_ENABLED=true
mvn spring-boot:run

# 冒烟：真实加载 ONNX 验证相关 > 不相关
RAG_RERANK_SMOKE=true JAVA_HOME=/e/Java/jdk-21.0.5 mvn -Dtest=CrossEncoderRerankerSmokeTest test
```
