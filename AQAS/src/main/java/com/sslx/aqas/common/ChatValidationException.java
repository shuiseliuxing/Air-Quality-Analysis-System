package com.sslx.aqas.common;

import lombok.Getter;

/**
 * 流式对话开始前的校验失败，仍按普通 JSON 信封返回给客户端
 */
@Getter
public class ChatValidationException extends RuntimeException {

    private final int code;

    public ChatValidationException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }
}
