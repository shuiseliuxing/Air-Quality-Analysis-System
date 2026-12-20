package com.sslx.aqas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AnalysisStreamExecutorConfig {

    /**
     * 流式分析比聊天更占线程：主报告流（最长4分钟）之后还要在同一线程上阻塞生成建议。
     * 独立小池，避免复用 chatStreamExecutor 时饿死交互式聊天。
     */
    @Bean("analysisStreamExecutor")
    public ThreadPoolTaskExecutor analysisStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(10);
        executor.setThreadNamePrefix("analysis-stream-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 传播调用线程的 SecurityContext，否则池线程内取不到当前用户
        executor.setTaskDecorator(DelegatingSecurityContextRunnable::new);
        return executor;
    }
}
