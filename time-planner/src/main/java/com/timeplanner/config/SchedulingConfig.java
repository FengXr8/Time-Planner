package com.timeplanner.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 开启定时任务（模块 C 的 00:30 清单生成骨架用）
 * 独立配置类，避免改动启动类
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
