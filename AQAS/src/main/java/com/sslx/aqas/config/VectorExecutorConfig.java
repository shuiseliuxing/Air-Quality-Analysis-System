package com.sslx.aqas.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class VectorExecutorConfig {

    /**
     * 向量化是长任务（一份大 PDF 要抽正文、切块、按 10 条一批调百炼），
     * 不能复用 chatStreamExecutor，否则会占住流式对话的线程。
     * 串行处理即可：并发向量化对百炼的限流没有好处，反而容易触发 400。
     */
    @Bean("knowledgeVectorExecutor")
    public ThreadPoolTaskExecutor knowledgeVectorExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("kb-vector-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        return executor;
    }
}
