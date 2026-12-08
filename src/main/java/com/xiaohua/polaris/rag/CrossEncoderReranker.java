package com.xiaohua.polaris.rag;

import java.io.IOException;
import java.nio.LongBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.djl.util.PairList;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * 本地 cross-encoder 重排（BAAI/bge-reranker-base 的 Xenova ONNX 量化导出）。
 * 输入「查询 + 片段」，输出一个相关性 logit，经 sigmoid 归一化到 0..1。
 * 仅在 polaris.rag.rerank.enabled=true 时加载；模型缺失则启动失败。
 */
@Component
@ConditionalOnProperty(name = "polaris.rag.rerank.enabled", havingValue = "true")
public class CrossEncoderReranker implements Reranker {

    private static final Logger log = LoggerFactory.getLogger(CrossEncoderReranker.class);

    private final ResourceLoader resourceLoader;
    private final String modelUri;
    private final String tokenizerUri;
    private final int maxLength;

    private OrtEnvironment environment;
    private OrtSession session;
    private HuggingFaceTokenizer tokenizer;

    public CrossEncoderReranker(ResourceLoader resourceLoader,
            @Value("${polaris.rag.rerank.model-uri:file:./models/bge-reranker-base/model_quantized.onnx}") String modelUri,
            @Value("${polaris.rag.rerank.tokenizer-uri:file:./models/bge-reranker-base/tokenizer.json}") String tokenizerUri,
            @Value("${polaris.rag.rerank.max-length:512}") int maxLength) {
        this.resourceLoader = resourceLoader;
        this.modelUri = modelUri;
        this.tokenizerUri = tokenizerUri;
        this.maxLength = maxLength;
    }

    @PostConstruct
    void init() throws IOException, OrtException {
        Path modelPath = requireFile(modelUri, "重排模型");
        Path tokenizerPath = requireFile(tokenizerUri, "重排 tokenizer");
        this.environment = OrtEnvironment.getEnvironment();
        this.session = environment.createSession(modelPath.toString(), new OrtSession.SessionOptions());
        Map<String, String> options = Map.of(
                "padding", "true",
                "truncation", "true",
                "maxLength", String.valueOf(maxLength));
        this.tokenizer = HuggingFaceTokenizer.newInstance(tokenizerPath, options);
        log.info("重排模型加载完成，model={}，inputs={}", modelUri, session.getInputNames());
    }

    private Path requireFile(String uri, String label) throws IOException {
        Resource resource = resourceLoader.getResource(uri);
        if (!resource.exists()) {
            throw new IllegalStateException(label + "文件不存在：" + uri);
        }
        return resource.getFile().toPath();
    }

    @Override
    public List<Document> rerank(String query, List<Document> documents, int topK) {
        if (documents == null || documents.isEmpty() || topK <= 0) {
            return List.of();
        }
        List<String> passages = documents.stream().map(Document::getText).toList();
        double[] scores = scoreAll(query, passages);
        List<Document> scored = new ArrayList<>(documents.size());
        for (int i = 0; i < documents.size(); i++) {
            scored.add(documents.get(i).mutate().score(scores[i]).build());
        }
        scored.sort(Comparator.comparingDouble(
                (Document document) -> document.getScore() == null ? 0.0 : document.getScore()).reversed());
        return scored.size() > topK ? new ArrayList<>(scored.subList(0, topK)) : scored;
    }

    /** 对一组候选做一次 batch 前向，返回与 passages 等长的 sigmoid 分数。 */
    double[] scoreAll(String query, List<String> passages) {
        if (passages.isEmpty()) {
            return new double[0];
        }
        String safeQuery = query == null ? "" : query;
        PairList<String, String> pairs = new PairList<>(passages.size());
        for (String passage : passages) {
            pairs.add(safeQuery, passage == null ? "" : passage);
        }
        Encoding[] encodings = tokenizer.batchEncode(pairs);
        int batch = encodings.length;
        int length = 0;
        for (Encoding encoding : encodings) {
            length = Math.max(length, encoding.getIds().length);
        }
        if (length == 0) {
            return new double[batch];
        }
        long[] ids = new long[batch * length];
        long[] masks = new long[batch * length];
        long[] types = new long[batch * length];
        for (int row = 0; row < batch; row++) {
            Encoding encoding = encodings[row];
            int offset = row * length;
            System.arraycopy(encoding.getIds(), 0, ids, offset, encoding.getIds().length);
            System.arraycopy(encoding.getAttentionMask(), 0, masks, offset, encoding.getAttentionMask().length);
            long[] typeIds = encoding.getTypeIds();
            System.arraycopy(typeIds, 0, types, offset, typeIds.length);
        }
        Map<String, OnnxTensor> inputs = new HashMap<>();
        try {
            for (String name : session.getInputNames()) {
                if (name.contains("input_ids")) {
                    inputs.put(name, longTensor(ids, batch, length));
                } else if (name.contains("attention_mask")) {
                    inputs.put(name, longTensor(masks, batch, length));
                } else if (name.contains("token_type_ids")) {
                    inputs.put(name, longTensor(types, batch, length));
                }
            }
            try (OrtSession.Result result = session.run(inputs)) {
                return toScores((OnnxTensor) result.get(0), batch);
            }
        } catch (OrtException ex) {
            throw new IllegalStateException("重排推理失败", ex);
        } finally {
            inputs.values().forEach(OnnxTensor::close);
        }
    }

    double score(String query, String passage) {
        double[] scores = scoreAll(query, List.of(passage == null ? "" : passage));
        return scores.length == 0 ? 0.0 : scores[0];
    }

    private OnnxTensor longTensor(long[] values, int rows, int cols) throws OrtException {
        return OnnxTensor.createTensor(environment, LongBuffer.wrap(values), new long[] {rows, cols});
    }

    private static double[] toScores(OnnxTensor tensor, int batch) throws OrtException {
        Object value = tensor.getValue();
        if (value instanceof float[][] matrix) {
            double[] scores = new double[batch];
            for (int i = 0; i < batch; i++) {
                scores[i] = sigmoid(matrix[i][0]);
            }
            return scores;
        }
        if (value instanceof float[] flat) {
            double[] scores = new double[batch];
            for (int i = 0; i < batch; i++) {
                scores[i] = sigmoid(flat[i]);
            }
            return scores;
        }
        throw new IllegalStateException("非预期的重排输出类型：" + value.getClass());
    }

    private static double sigmoid(float value) {
        return 1.0 / (1.0 + Math.exp(-value));
    }

    @PreDestroy
    void close() throws OrtException {
        if (session != null) {
            session.close();
        }
        if (tokenizer != null) {
            tokenizer.close();
        }
    }
}
