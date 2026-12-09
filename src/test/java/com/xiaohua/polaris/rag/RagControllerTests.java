package com.xiaohua.polaris.rag;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagControllerTests {

    @Test
    void returnsAnswerWithSources() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        VectorStore vectorStore = mock(VectorStore.class);
        Document document = new Document("资料片段",
                Map.of("source", "polaris-rag.md", "title", "RAG", "chunkIndex", 1));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(document));
        when(chatClient.prompt().user(anyString()).call().chatResponse())
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("根据资料回答")))));

        RagController controller = new RagController(chatClient, vectorStore, Optional.empty(), 4, 8, 0.0, 0.0);
        RagResponse actual = controller.chat(new RagRequest("topK 默认多少？"));

        assertThat(actual.content()).isEqualTo("根据资料回答");
        assertThat(actual.sources()).containsExactly(new RagSource("polaris-rag.md", "RAG", 1, null));
    }

    @Test
    void appliesRerankerOrdering() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        VectorStore vectorStore = mock(VectorStore.class);
        Document first = new Document("片段A", Map.of("source", "a.md", "title", "A", "chunkIndex", 0));
        Document second = new Document("片段B", Map.of("source", "b.md", "title", "B", "chunkIndex", 0));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(first, second));
        when(chatClient.prompt().user(anyString()).call().chatResponse())
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("答")))));
        Reranker reranker = (query, docs, topK) -> List.of(
                docs.get(1).mutate().score(0.9).build(),
                docs.get(0).mutate().score(0.2).build());

        RagController controller = new RagController(chatClient, vectorStore, Optional.of(reranker), 4, 8, 0.0, 0.0);
        RagResponse actual = controller.chat(new RagRequest("问题"));

        assertThat(actual.sources()).extracting(RagSource::source).containsExactly("b.md", "a.md");
        assertThat(actual.sources()).extracting(RagSource::score).containsExactly(0.9, 0.2);
    }

    @Test
    void rejectsBlankMessage() {
        RagController controller = new RagController(
                mock(ChatClient.class), mock(VectorStore.class), Optional.empty(), 4, 8, 0.0, 0.0);

        assertThatThrownBy(() -> controller.chat(new RagRequest(" ")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("message");
                });
    }

    @Test
    void rejectsTooLongMessage() {
        RagController controller = new RagController(
                mock(ChatClient.class), mock(VectorStore.class), Optional.empty(), 4, 8, 0.0, 0.0);

        assertThatThrownBy(() -> controller.chat(new RagRequest("x".repeat(2001))))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("2000");
                });
    }

    @Test
    void dropsDocumentsBelowRerankMinScore() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        VectorStore vectorStore = mock(VectorStore.class);
        Document first = new Document("片段A", Map.of("source", "a.md", "title", "A", "chunkIndex", 0));
        Document second = new Document("片段B", Map.of("source", "b.md", "title", "B", "chunkIndex", 0));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(first, second));
        when(chatClient.prompt().user(anyString()).call().chatResponse())
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("答")))));
        Reranker reranker = (query, docs, topK) -> List.of(
                docs.get(0).mutate().score(0.9).build(),
                docs.get(1).mutate().score(0.05).build());

        RagController controller = new RagController(
                chatClient, vectorStore, Optional.of(reranker), 4, 8, 0.0, 0.1);
        RagResponse actual = controller.chat(new RagRequest("问题"));

        assertThat(actual.sources()).extracting(RagSource::source).containsExactly("a.md");
    }
}
