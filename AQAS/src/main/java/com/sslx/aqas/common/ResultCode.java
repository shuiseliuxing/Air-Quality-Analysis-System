package com.sslx.aqas.common;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 常用响应状态码枚举
 */
@Getter
@AllArgsConstructor
public enum ResultCode {

    // 成功
    SUCCESS(200, "操作成功"),

    // 客户端错误
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未授权，请先登录"),
    FORBIDDEN(403, "权限不足，拒绝访问"),
    NOT_FOUND(404, "请求资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不允许"),
    CONFLICT(409, "资源冲突"),
    TOO_MANY_REQUESTS(429, "请求过于频繁"),

    // 服务端错误
    INTERNAL_ERROR(500, "服务器内部错误"),
    SERVICE_UNAVAILABLE(503, "服务暂不可用"),

    // 业务错误
    USER_NOT_FOUND(1001, "用户不存在"),
    USERNAME_OR_PASSWORD_ERROR(1002, "用户名或密码错误"),
    USERNAME_ALREADY_EXISTS(1003, "用户名已存在"),
    INVALID_TOKEN(1004, "无效的Token"),
    TOKEN_EXPIRED(1005, "Token已过期"),
    ACCOUNT_DISABLED(1006, "账号已被禁用"),
    EMAIL_ALREADY_EXISTS(1007, "邮箱已被注册"),
    VALIDATION_FAILED(1008, "参数校验失败"),

    // 业务成功
    LOGIN_SUCCESS(2001, "登录成功"),
    REGISTER_SUCCESS(2002, "注册成功");

    /**
     * 状态码
     */
    private final int code;

    /**
     * 状态消息
     */
    private final String message;
}
