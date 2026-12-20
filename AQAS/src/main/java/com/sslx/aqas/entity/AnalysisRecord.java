package com.sslx.aqas.entity;

import com.sslx.aqas.config.LongArrayTypeHandler;
import com.sslx.aqas.config.JsonbTypeHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName(value = "analysis_record", autoResultMap = true)
public class AnalysisRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField(value = "data_ids", typeHandler = LongArrayTypeHandler.class)
    private Long[] dataIds;

    @TableField(value = "file_ids", typeHandler = LongArrayTypeHandler.class)
    private Long[] fileIds;

    @TableField("source_type")
    private String sourceType;

    @TableField("overall_aqi")
    private Integer overallAqi;

    @TableField("indoor_aqi")
    private Integer indoorAqi;

    @TableField("outdoor_aqi")
    private Integer outdoorAqi;

    @TableField("health_risk_level")
    private String healthRiskLevel;

    @TableField("ai_analysis")
    private String aiAnalysis;

    @TableField(value = "ai_suggestions", typeHandler = JsonbTypeHandler.class)
    private String aiSuggestions;

    @TableField("data_feedback")
    private String dataFeedback;

    @TableField("model_used")
    private String modelUsed;

    @TableField("tokens_consumed")
    private Integer tokensConsumed;

    @TableField("response_time_ms")
    private Integer responseTimeMs;

    @TableField(value = "stats_data", typeHandler = JsonbTypeHandler.class)
    private String statsData;

    @TableField(value = "weather_data", typeHandler = JsonbTypeHandler.class)
    private String weatherData;

    /** pending-待复核 / approved-已核验无误 / flagged-存在偏差 */
    @TableField("review_status")
    private String reviewStatus;

    @TableField("review_note")
    private String reviewNote;

    @TableField("reviewed_by")
    private Long reviewedBy;

    @TableField("reviewed_at")
    private LocalDateTime reviewedAt;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
