package com.sslx.aqas.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName(value = "air_quality_data", autoResultMap = true)
public class AirQualityData {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("file_id")
    private Long fileId;

    @TableField("data_source")
    private String dataSource;

    @TableField("data_type")
    private String dataType;

    @TableField("location_type")
    private String locationType;

    @TableField("location_name")
    private String locationName;

    @TableField("city")
    private String city;

    @TableField("pm25")
    private BigDecimal pm25;

    @TableField("pm10")
    private BigDecimal pm10;

    @TableField("so2")
    private BigDecimal so2;

    @TableField("no2")
    private BigDecimal no2;

    @TableField("o3")
    private BigDecimal o3;

    @TableField("co")
    private BigDecimal co;

    @TableField("formaldehyde")
    private BigDecimal formaldehyde;

    @TableField("tvoc")
    private BigDecimal tvoc;

    @TableField("temperature")
    private BigDecimal temperature;

    @TableField("humidity")
    private BigDecimal humidity;

    @TableField("wind_speed")
    private BigDecimal windSpeed;

    @TableField(value = "summary_stats", typeHandler = JacksonTypeHandler.class)
    private Object summaryStats;

    @TableField("sample_time")
    private LocalDateTime sampleTime;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
