package com.xiaohua.polaris.rag;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 手动评估：真实加载本地 embedding + cross-encoder，采集重排分数分布，
 * 用于校准 polaris.rag.rerank.min-score。
 * 默认跳过；执行 RAG_RERANK_SMOKE=true mvn -Dtest=RagRerankEvalSmokeTest test。
 */
@EnabledIfEnvironmentVariable(named = "RAG_RERANK_SMOKE", matches = "true")
class RagRerankEvalSmokeTest {

    private record Case(String question, String expectedSource) {
    }

    private static final List<Case> CASES = List.of(
            new Case("多轮对话的记忆存在哪个数据库和表？", "polaris-chat.md"),
            new Case("流式输出有哪些 SSE 事件？", "polaris-chat.md"),
            new Case("结构化抽取失败返回什么状态码？", "polaris-chat.md"),
            new Case("提示词模板放在哪里，用什么占位符？", "polaris-chat.md"),
            new Case("单个工具最多调用几次？", "polaris-tools.md"),
            new Case("工具结果太长会怎么处理？", "polaris-tools.md"),
            new Case("RAG 为什么使用本地嵌入模型？", "polaris-rag.md"),
            new Case("RAG 的 topK 默认是多少？", "polaris-rag.md"),
            new Case("RAG 使用什么向量库？", "polaris-rag.md"),
            new Case("换嵌入模型后为什么要重建索引？", "polaris-rag.md"));

    private static final List<String> NEGATIVE_QUESTIONS = List.of(
            "今天上海天气怎么样？",
            "推荐一部好看的科幻电影",
            "如何用 Python 读取 Excel 文件？");

    private static final int CANDIDATE_K = 8;

    private static final double MIN_SCORE = 0.1;

    @Test
    void reportsRerankScoreDistribution() throws Exception {
        TransformersEmbeddingModel model = new TransformersEmbeddingModel();
        model.setModelResource(new FileSystemResource("models/bge-small-zh-v1.5/model.onnx"));
        model.setTokenizerResource(new FileSystemResource("models/bge-small-zh-v1.5/tokenizer.json"));
        model.afterPropertiesSet();

        CrossEncoderReranker reranker = new CrossEncoderReranker(new DefaultResourceLoader(),
                "file:./models/bge-reranker-base/model_quantized.onnx",
                "file:./models/bge-reranker-base/tokenizer.json",
                512);
        reranker.init();
        try {
            VectorStore vectorStore = SimpleVectorStore.builder(model).build();
            new RagKnowledgeBase(vectorStore, "classpath:knowledge/*.md", 200).reload();

            double minExpected = Double.MAX_VALUE;
            double maxNegative = 0.0;
            for (Case testCase : CASES) {
                List<Document> candidates = retrieve(vectorStore, testCase.question());
                List<Document> reranked = reranker.rerank(testCase.question(), candidates, CANDIDATE_K);
                double expected = expectedScore(reranked, testCase.expectedSource());
                minExpected = Math.min(minExpected, expected);
                System.out.printf("RERANK_EVAL\texpected=%s\texpectedScore=%.4f\ttopScores=%s\tquestion=%s%n",
                        testCase.expectedSource(), expected, scores(reranked), testCase.question());
            }
            for (String question : NEGATIVE_QUESTIONS) {
                List<Document> candidates = retrieve(vectorStore, question);
                List<Document> reranked = reranker.rerank(question, candidates, CANDIDATE_K);
                double top = reranked.isEmpty() ? 0.0 : score(reranked.get(0));
                maxNegative = Math.max(maxNegative, top);
                System.out.printf("RERANK_EVAL_NEGATIVE\ttopScores=%s\tquestion=%s%n",
                        scores(reranked), question);
            }
            System.out.printf("RERANK_EVAL_SUMMARY\tminExpected=%.4f\tmaxNegative=%.4f\tminScore=%.2f%n",
                    minExpected, maxNegative, MIN_SCORE);
            assertThat(minExpected).isGreaterThan(MIN_SCORE);
            assertThat(maxNegative).isLessThan(MIN_SCORE);
        } finally {
            reranker.close();
            model.close();
        }
    }

    private static List<Document> retrieve(VectorStore vectorStore, String question) {
        return vectorStore.similaritySearch(SearchRequest.builder()
                .query(question)
                .topK(CANDIDATE_K)
                .similarityThreshold(0.0)
                .build());
    }

    private static double expectedScore(List<Document> documents, String expectedSource) {
        return documents.stream()
                .filter(document -> expectedSource.equals(document.getMetadata().get("source")))
                .mapToDouble(RagRerankEvalSmokeTest::score)
                .max()
                .orElse(0.0);
    }

    private static String scores(List<Document> documents) {
        return documents.stream()
                .map(document -> String.format("%.4f", score(document)))
                .toList()
                .toString();
    }

    private static double score(Document document) {
        return document.getScore() == null ? 0.0 : document.getScore();
    }
}
