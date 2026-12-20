package com.sslx.aqas.dto;

import lombok.Data;

import java.util.List;

/**
 * 用户信息更新DTO（首次登录完善资料）
 */
@Data
public class UserProfileUpdateDTO {

    /**
     * 房间面积（平方米）
     */
    private Double roomArea;

    /**
     * 通风情况
     */
    private String ventilation;

    /**
     * 敏感人群
     */
    private List<String> sensitivePeople;

    /**
     * 健康关注点
     */
    private List<String> healthFocus;

    /**
     * 城市
     */
    private String city;

    /**
     * 环境类型
     */
    private String environmentType;
}
