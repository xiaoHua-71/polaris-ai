package com.xiaohua.polaris.rag;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.xiaohua.polaris.observability.TraceAdvisor;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "polaris.rag.enabled", havingValue = "true", matchIfMissing = true)
public class RagConfig {

    @Bean
    VectorStore ragVectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    @Bean
    ChatClient ragChatClient(ChatClient.Builder builder, TraceAdvisor traceAdvisor) {
        return builder
                .defaultSystem("你是 Polaris。只根据用户提供的检索资料回答；资料不足以回答时明确说不知道，不要编造。")
                .defaultAdvisors(traceAdvisor)
                .build();
    }
}
