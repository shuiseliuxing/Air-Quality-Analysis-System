package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.AnalysisRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

public interface AnalysisService {

    Result<?> analyze(Long userId, AnalysisRequest request);

    SseEmitter analyzeStream(Long userId, AnalysisRequest request);

    Result<?> getRecordList(Long userId, Integer page, Integer size);

    Result<?> getRecordDetail(Long userId, Long recordId);

    Result<?> deleteRecord(Long userId, Long recordId);

    Result<?> deleteRecordsBatch(Long userId, List<Long> ids);
}
