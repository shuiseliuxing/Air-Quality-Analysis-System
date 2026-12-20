package com.sslx.aqas.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("warning_report")
public class WarningReport {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    /** manual-手动 / login-当日登录 / auto-在线定时 */
    @TableField("trigger_source")
    private String triggerSource;

    /** generating-生成中 / done-完成 / failed-失败 */
    @TableField("status")
    private String status;

    @TableField("title")
    private String title;

    @TableField("content")
    private String content;

    @TableField("error_message")
    private String errorMessage;

    @TableField("tokens_consumed")
    private Integer tokensConsumed;

    @TableField("is_read")
    private Boolean isRead;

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