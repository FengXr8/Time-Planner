package com.timeplanner.plan.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 计划生成异步线程池：有界池，拒绝时抛异常给提交方（StudyPlanService 捕获后置 FAILED）
 */
@Configuration
@EnableAsync
public class PlanAsyncConfig {

    @Bean("planExecutor")
    public ThreadPoolTaskExecutor planExecutor() {
        ThreadPoolTaskExecutor e = new ThreadPoolTaskExecutor();
        e.setCorePoolSize(2);
        e.setMaxPoolSize(4);
        e.setQueueCapacity(20);
        e.setThreadNamePrefix("plan-gen-");
        e.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        e.initialize();
        return e;
    }
}
