package com.sslx.aqas.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户实体类
 */
@Data
@TableName(value = "users", autoResultMap = true)
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("username")
    private String username;

    @TableField("email")
    private String email;

    @TableField("password_hash")
    private String passwordHash;

    @TableField("role")
    private String role;

    /**
     * 用户状态：1-正常，0-禁用
     */
    @TableField("status")
    private Integer status;

    /**
     * 是否首次登录：true-是，false-否
     */
    @TableField("first_login")
    private Boolean firstLogin;

    /**
     * 房间面积（平方米）
     */
    @TableField("room_area")
    private Double roomArea;

    /**
     * 通风情况
     */
    @TableField("ventilation")
    private String ventilation;

    /**
     * 敏感人群（JSON数组）
     */
    @TableField(value = "sensitive_people", typeHandler = JacksonTypeHandler.class)
    private List<String> sensitivePeople;

    /**
     * 健康关注点（JSON数组）
     */
    @TableField(value = "health_focus", typeHandler = JacksonTypeHandler.class)
    private List<String> healthFocus;

    /**
     * 城市
     */
    @TableField("city")
    private String city;

    /**
     * 环境类型
     */
    @TableField("environment_type")
    private String environmentType;

    /**
     * 创建时间
     */
    @TableField("created_at")
    private LocalDateTime createdAt;

    /**
     * 最后登录时间
     */
    @TableField("last_login_at")
    private LocalDateTime lastLoginAt;

    /**
     * 最后活跃时间（认证过滤器按 60s 节流写入，供在线定时报告判定）
     */
    @TableField("last_active_at")
    private LocalDateTime lastActiveAt;

    /**
     * AI 记录的用户记忆（≤800字符），用户可在个人中心查看编辑
     */
    @TableField("memory")
    private String memory;

    /**
     * 融合预警报告订阅：开启后登录/在线定时自动推送；默认关，手动生成不受影响
     */
    @TableField("report_subscription")
    private Boolean reportSubscription;
}
