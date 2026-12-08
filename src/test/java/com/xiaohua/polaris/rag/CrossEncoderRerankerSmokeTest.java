package com.xiaohua.polaris.rag;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 手动验收：真实加载 bge-reranker-base ONNX 做交叉编码打分。
 * 默认跳过；先下载模型，再执行 RAG_RERANK_SMOKE=true mvn -Dtest=CrossEncoderRerankerSmokeTest test。
 */
@EnabledIfEnvironmentVariable(named = "RAG_RERANK_SMOKE", matches = "true")
class CrossEncoderRerankerSmokeTest {

    @Test
    void scoresRelevantHigherThanIrrelevant() throws Exception {
        CrossEncoderReranker reranker = new CrossEncoderReranker(new DefaultResourceLoader(),
                "file:./models/bge-reranker-base/model_quantized.onnx",
                "file:./models/bge-reranker-base/tokenizer.json",
                512);
        reranker.init();
        try {
            String query = "RAG 的 topK 默认是多少？";
            String relevantText = "RAG 检索默认返回 topK=4 条资料。";
            double relevant = reranker.score(query, relevantText);
            double irrelevant = reranker.score(query, "今天上海天气晴朗，适合出门。");

            assertThat(relevant).isGreaterThan(irrelevant);

            List<Document> top = reranker.rerank(query, List.of(
                    new Document("今天上海天气晴朗。"),
                    new Document("RAG 检索默认 topK=4。")), 1);

            assertThat(top).hasSize(1);
            assertThat(top.getFirst().getText()).contains("topK");

            List<String> candidates = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                candidates.add(i % 2 == 0 ? relevantText : "今天上海天气晴朗，适合出门。");
            }

            double[] batchScores = reranker.scoreAll(query, candidates);
            assertThat(batchScores).hasSize(candidates.size());
            for (int i = 0; i < batchScores.length; i++) {
                // 批量按最长序列补齐，量化模型在补齐后会有约 1e-3 的数值漂移，不影响排序
                assertThat(batchScores[i]).isCloseTo(reranker.score(query, candidates.get(i)), within(1e-2));
            }

            long bestSequential = Long.MAX_VALUE;
            long bestBatch = Long.MAX_VALUE;
            for (int round = 0; round < 5; round++) {
                long sequentialStart = System.nanoTime();
                for (String candidate : candidates) {
                    reranker.score(query, candidate);
                }
                bestSequential = Math.min(bestSequential, System.nanoTime() - sequentialStart);

                long batchStart = System.nanoTime();
                reranker.scoreAll(query, candidates);
                bestBatch = Math.min(bestBatch, System.nanoTime() - batchStart);
            }
            System.out.printf("RERANK_TIMING\tcandidates=%d\tsequentialBestMs=%.1f\tbatchBestMs=%.1f%n",
                    candidates.size(), bestSequential / 1e6, bestBatch / 1e6);
        } finally {
            reranker.close();
        }
    }
}
