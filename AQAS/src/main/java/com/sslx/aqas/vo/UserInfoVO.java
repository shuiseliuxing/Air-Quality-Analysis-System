package com.sslx.aqas.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户信息VO（简化版，用于后台展示）
 */
@Data
public class UserInfoVO {

    private Long id;
    private String username;
    private String role;
    private Integer status;
    private String city;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
}
