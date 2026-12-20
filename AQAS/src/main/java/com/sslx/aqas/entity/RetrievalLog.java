package com.sslx.aqas.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.sslx.aqas.config.LongArrayTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName(value = "retrieval_log", autoResultMap = true)
public class RetrievalLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField(value = "knowledge_ids", typeHandler = LongArrayTypeHandler.class)
    private Long[] knowledgeIds;

    @TableField("created_at")
    private LocalDateTime createdAt;
}