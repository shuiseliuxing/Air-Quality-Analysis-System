package com.sslx.aqas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class SseExecutorConfig {

    /**
     * 每个流式回复会独占一个线程直到结束（阻塞读取上游 SSE），因此 maxPoolSize 即最大并发流数。
     * 队列满后直接拒绝，由调用方转成"服务繁忙"提示，避免请求无限排队。
     */
    @Bean("chatStreamExecutor")
    public ThreadPoolTaskExecutor chatStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("chat-stream-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 传播调用线程的 SecurityContext，否则池线程内取不到当前用户
        executor.setTaskDecorator(DelegatingSecurityContextRunnable::new);
        return executor;
    }
}
