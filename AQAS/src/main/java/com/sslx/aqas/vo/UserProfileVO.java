package com.sslx.aqas.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户信息VO
 */
@Data
public class UserProfileVO {

    private Long id;
    private String username;
    private String role;
    private Integer status;
    private Boolean firstLogin;
    private Double roomArea;
    private String ventilation;
    private List<String> sensitivePeople;
    private List<String> healthFocus;
    private String city;
    private String environmentType;
    private LocalDateTime createdAt;
    private LocalDateTime lastLoginAt;
    private String memory;
    private Long analysisCount;
}
