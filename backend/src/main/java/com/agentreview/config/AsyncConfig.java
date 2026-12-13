package com.agentreview.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 异步任务线程池。评审任务在此执行，禁止使用 new Thread。
 */
@Configuration
public class AsyncConfig {

    /** 评审任务线程池 Bean 名称。注意不能与 ReviewTaskExecutor 组件的默认 bean 名冲突。 */
    public static final String TASK_POOL = "reviewTaskPool";

    @Bean(name = TASK_POOL)
    public Executor reviewTaskPool() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("review-task-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
