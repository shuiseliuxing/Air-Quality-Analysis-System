package com.sslx.aqas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class ReportExecutorConfig {

    /**
     * 融合报告异步生成，独立于 chat/analysis 线程池。队列满直接拒绝，调用方落 failed。
     * decorator 传播请求线程的 SecurityContext（手动触发）；登录/定时线程无上下文，
     * 由 ReportServiceImpl 在任务内显式设置，保证 ai_call_log 的 user_id 归属。
     */
    @Bean("reportExecutor")
    public ThreadPoolTaskExecutor reportExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("report-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setTaskDecorator(DelegatingSecurityContextRunnable::new);
        return executor;
    }
}