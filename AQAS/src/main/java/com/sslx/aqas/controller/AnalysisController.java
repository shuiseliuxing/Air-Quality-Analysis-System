package com.sslx.aqas.controller;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.AnalysisRequest;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.AnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/analysis")
@RequiredArgsConstructor
public class AnalysisController {

    private final AnalysisService analysisService;

    @PostMapping("/analyze")
    public Result<?> analyze(@RequestBody AnalysisRequest request) {
        return analysisService.analyze(SecurityUtils.getCurrentUserId(), request);
    }

    @PostMapping(value = "/analyze/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyzeStream(@RequestBody AnalysisRequest request) {
        return analysisService.analyzeStream(SecurityUtils.getCurrentUserId(), request);
    }

    @GetMapping("/records")
    public Result<?> getRecordList(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return analysisService.getRecordList(SecurityUtils.getCurrentUserId(), page, size);
    }

    @GetMapping("/records/{id}")
    public Result<?> getRecordDetail(@PathVariable Long id) {
        return analysisService.getRecordDetail(SecurityUtils.getCurrentUserId(), id);
    }

    @DeleteMapping("/records/{id}")
    public Result<?> deleteRecord(@PathVariable Long id) {
        return analysisService.deleteRecord(SecurityUtils.getCurrentUserId(), id);
    }

    @DeleteMapping("/records/batch")
    public Result<?> deleteRecordsBatch(@RequestBody List<Long> ids) {
        return analysisService.deleteRecordsBatch(SecurityUtils.getCurrentUserId(), ids);
    }
}
