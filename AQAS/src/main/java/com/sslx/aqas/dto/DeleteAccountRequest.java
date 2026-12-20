package com.sslx.aqas.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 自助注销账户请求DTO（需验证当前密码）
 */
@Data
public class DeleteAccountRequest {

    @NotBlank(message = "密码不能为空")
    private String password;
}