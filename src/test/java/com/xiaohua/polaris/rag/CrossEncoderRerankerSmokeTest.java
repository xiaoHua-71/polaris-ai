package com.xiaohua.polaris.rag;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;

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
            double relevant = reranker.score(query, "RAG 检索默认返回 topK=4 条资料。");
            double irrelevant = reranker.score(query, "今天上海天气晴朗，适合出门。");

            assertThat(relevant).isGreaterThan(irrelevant);

            List<Document> top = reranker.rerank(query, List.of(
                    new Document("今天上海天气晴朗。"),
                    new Document("RAG 检索默认 topK=4。")), 1);

            assertThat(top).hasSize(1);
            assertThat(top.getFirst().getText()).contains("topK");
        } finally {
            reranker.close();
        }
    }
}
