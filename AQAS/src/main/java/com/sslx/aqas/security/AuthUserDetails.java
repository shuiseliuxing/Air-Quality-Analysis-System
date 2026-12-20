package com.sslx.aqas.security;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 认证用户详情，存入Authentication.details中方便后续获取
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthUserDetails {
    private Long userId;
    private String username;
    private String role;
}
