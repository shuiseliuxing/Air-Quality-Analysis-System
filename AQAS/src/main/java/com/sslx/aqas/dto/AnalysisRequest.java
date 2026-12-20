package com.sslx.aqas.dto;

import lombok.Data;

@Data
public class AnalysisRequest {
    private Long[] fileIds;
    private Long[] dataIds;
    private String city;
    private String sourceType;
    /** 用户本次分析的补充说明（可选，临时填写，不持久化），作为背景/关注点拼入 prompt */
    private String userNote;
}
