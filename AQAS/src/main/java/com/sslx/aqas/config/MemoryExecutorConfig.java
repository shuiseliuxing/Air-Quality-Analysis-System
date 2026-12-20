package com.sslx.aqas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class MemoryExecutorConfig {

    /**
     * 记忆提取异步执行，独立于被 SSE 阻塞占满的 chat/analysis 线程池。
     * 队列满直接拒绝，由调用方 best-effort 丢弃，绝不阻塞主流程。
     */
    @Bean("memoryExecutor")
    public ThreadPoolTaskExecutor memoryExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("memory-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 传播调用线程的 SecurityContext，否则池线程内取不到当前用户
        executor.setTaskDecorator(DelegatingSecurityContextRunnable::new);
        return executor;
    }
}