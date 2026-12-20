package com.sslx.aqas.common;

/**
 * 客户端断开或 emitter 已终止的内部信号，用于中断上游流式读取
 */
public class StreamCancelledException extends RuntimeException {

    public StreamCancelledException() {
        super("流式输出已取消");
    }

    public StreamCancelledException(Throwable cause) {
        super("流式输出已取消", cause);
    }
}
