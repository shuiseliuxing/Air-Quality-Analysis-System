package com.sslx.aqas.service;

import com.sslx.aqas.entity.AiCallLog;
import com.sslx.aqas.entity.RetrievalLog;
import com.sslx.aqas.mapper.AiCallLogMapper;
import com.sslx.aqas.mapper.RetrievalLogMapper;
import com.sslx.aqas.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class StatsLogService {

    private final RetrievalLogMapper retrievalLogMapper;
    private final AiCallLogMapper aiCallLogMapper;

    public void logRetrieval(RetrievalLog row) {
        if (row == null) return;
        try {
            retrievalLogMapper.insert(row);
        } catch (Exception e) {
            log.warn("检索日志写入失败(忽略): {}", e.getMessage());
        }
    }

    public void logAiCall(String model, Integer prompt, Integer completion, Integer total, String callType) {
        try {
            AiCallLog row = new AiCallLog();
            row.setModel(model);
            row.setCallType(callType);
            row.setPromptTokens(prompt);
            row.setCompletionTokens(completion);
            row.setTotalTokens(total);
            row.setCreatedAt(LocalDateTime.now());
            try {
                row.setUserId(SecurityUtils.getCurrentUserId());
            } catch (Exception ignored) {
            }
            aiCallLogMapper.insert(row);
        } catch (Exception e) {
            log.warn("AI调用日志写入失败(忽略): {}", e.getMessage());
        }
    }
}