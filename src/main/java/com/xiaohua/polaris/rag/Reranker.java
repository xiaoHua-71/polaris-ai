package com.xiaohua.polaris.rag;

import java.util.List;

import org.springframework.ai.document.Document;

/**
 * 检索结果重排。入参是向量召回的一批候选，返回按相关性排序、截断到 topK 的结果，
 * 每条 Document 的 score 会被替换为重排分数。
 */
public interface Reranker {

    List<Document> rerank(String query, List<Document> documents, int topK);
}
