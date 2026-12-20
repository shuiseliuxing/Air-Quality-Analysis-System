package com.sslx.aqas.service;

import java.util.List;

public interface KnowledgeService {

    /**
     * 检索到的知识片段。用自有类型而不是 Spring AI 的 Document，避免框架类型泄漏到对话服务里。
     */
    record Chunk(Long knowledgeId, String title, String content, Double score) {
    }

    /**
     * 向量库中的切片明细，供审核端预览与 OCR 质量核验。
     */
    record ChunkDetail(String id, Integer chunkIndex, String content, int charCount) {
    }

    /**
     * RAG 召回测试命中项，包含相似度与文档上架状态。
     */
    record SearchHit(Long knowledgeId, String title, String category, Double score, String content, Boolean enabled) {
    }

    void vectorize(Long knowledgeId);

    List<Chunk> retrieve(String question);

    void deleteVectors(Long knowledgeId);

    List<ChunkDetail> getChunks(Long knowledgeId);

    void updateVectorMetadata(Long knowledgeId, String title, String category);

    List<SearchHit> searchTest(String query, Integer topK, Double threshold, boolean includeDisabled);
}
