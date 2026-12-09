package com.xiaohua.polaris.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/rag")
@ConditionalOnProperty(name = "polaris.rag.enabled", havingValue = "true", matchIfMissing = true)
public class RagController {

    private static final Logger log = LoggerFactory.getLogger(RagController.class);

    private static final int MAX_MESSAGE_LENGTH = 2000;

    private final ChatClient ragChatClient;
    private final VectorStore ragVectorStore;
    private final Reranker reranker;
    private final int topK;
    private final int candidateK;
    private final double similarityThreshold;
    private final double rerankMinScore;

    public RagController(@Qualifier("ragChatClient") ChatClient ragChatClient,
            @Qualifier("ragVectorStore") VectorStore ragVectorStore,
            Optional<Reranker> reranker,
            @Value("${polaris.rag.top-k:4}") int topK,
            @Value("${polaris.rag.rerank.candidate-k:8}") int candidateK,
            @Value("${polaris.rag.similarity-threshold:0.35}") double similarityThreshold,
            @Value("${polaris.rag.rerank.min-score:0.1}") double rerankMinScore) {
        this.ragChatClient = ragChatClient;
        this.ragVectorStore = ragVectorStore;
        this.reranker = reranker.orElse(null);
        this.topK = Math.max(1, topK);
        this.candidateK = Math.max(this.topK, candidateK);
        this.similarityThreshold = similarityThreshold;
        this.rerankMinScore = Math.max(0.0, rerankMinScore);
    }

    @PostMapping("/chat")
    public RagResponse chat(@RequestBody RagRequest request) {
        validate(request);

        int fetchK = reranker != null ? candidateK : topK;
        List<Document> found = ragVectorStore.similaritySearch(SearchRequest.builder()
                .query(request.message())
                .topK(fetchK)
                .similarityThreshold(similarityThreshold)
                .build());
        List<Document> selected = select(request.message(), found);

        ChatResponse response = ragChatClient.prompt()
                .user(buildPrompt(buildContext(selected), request.message()))
                .call()
                .chatResponse();

        List<RagSource> sources = sources(selected);
        log.debug("RAG 问答完成，召回 {} 条，选中 {} 条：{}", found.size(), sources.size(),
                sources.stream().map(RagSource::source).toList());
        return new RagResponse(content(response), sources);
    }

    private List<Document> select(String query, List<Document> found) {
        if (found == null || found.isEmpty()) {
            return List.of();
        }
        if (reranker != null) {
            List<Document> reranked = reranker.rerank(query, found, topK);
            if (rerankMinScore <= 0) {
                return reranked;
            }
            return reranked.stream()
                    .filter(document -> document.getScore() != null && document.getScore() >= rerankMinScore)
                    .toList();
        }
        return found.size() > topK ? new ArrayList<>(found.subList(0, topK)) : found;
    }

    private static String buildContext(List<Document> documents) {
        if (documents.isEmpty()) {
            return "（无检索资料）";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < documents.size(); i++) {
            Document document = documents.get(i);
            builder.append('[').append(i + 1).append("] ")
                    .append(text(document.getMetadata().get("source"))).append('\n')
                    .append(document.getText()).append("\n\n");
        }
        return builder.toString();
    }

    private static String buildPrompt(String context, String question) {
        return "请只依据下面提供的检索资料回答用户问题；资料不足以回答时，直接说明无法根据现有资料回答，不要编造。\n\n"
                + "资料：\n" + context + "\n问题：" + question;
    }

    private static String content(ChatResponse response) {
        if (response == null || response.getResult() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private static List<RagSource> sources(List<Document> documents) {
        List<RagSource> sources = new ArrayList<>();
        for (Document document : documents) {
            Map<String, Object> metadata = document.getMetadata();
            sources.add(new RagSource(
                    text(metadata.get("source")),
                    text(metadata.get("title")),
                    metadata.get("chunkIndex") instanceof Number number ? number.intValue() : null,
                    document.getScore()));
        }
        return sources;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private static void validate(RagRequest request) {
        if (request == null || !StringUtils.hasText(request.message())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message 不能为空");
        }
        if (request.message().length() > MAX_MESSAGE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "message 长度不能超过 " + MAX_MESSAGE_LENGTH);
        }
    }
}
