package com.sslx.aqas.service;

public interface UserMemoryService {

    /** 读取用户记忆，null 归一化为 ""。 */
    String getMemory(Long userId);

    /** 手动保存记忆（截断到 800，单列写入，不碰结构化字段）。 */
    void updateMemory(Long userId, String memory);

    /** 交互完成后异步提取并合并记忆，best-effort，失败/拒绝不影响主流程。 */
    void extractAndMergeAsync(Long userId, String snippet);

    /** 构造注入 AI 提示的「用户记忆 + 旧结构化特征」块，无内容返回 ""。 */
    String buildMemoryPromptBlock(Long userId);
}