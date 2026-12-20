package com.sslx.aqas.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AnalysisRecordVO {
    private Long id;
    private String sourceType;
    private Integer overallAqi;
    private String healthRiskLevel;
    private String aiAnalysis;
    private Object aiSuggestions;
    private String dataFeedback;
    private String modelUsed;
    private Integer responseTimeMs;
    private String reviewStatus;
    private String reviewNote;
    private LocalDateTime createdAt;
}
