package com.timeplanner.plan.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * LLM HTTP 客户端超时配置。
 * RestClient 默认无限等待，这里显式限制：连接 5s / 读取 60s（生成单次超时由读取超时兜底）。
 * Spring AI 1.0 的 OpenAI 自动装配会复用容器中唯一的 RestClient.Builder。
 */
@Configuration
public class LlmClientConfig {

    @Bean
    public RestClient.Builder llmRestClientBuilder() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(60_000);
        return RestClient.builder().requestFactory(factory);
    }
}
