package com.timeplanner.plan.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * LLM HTTP 客户端超时配置。
 * RestClient 默认无限等待，这里显式限制：连接 5s / 读取 95s。
 * 读取超时设为略长于墙钟超时（90s），让 CompletableFuture.orTimeout 作为主超时，
 * HTTP 层作兜底——此前该 Bean 未被 Spring AI 自动装配采纳（899s 挂死的根因），
 * 加 @Primary 确保容器注入时优先使用本 Builder。
 */
@Configuration
public class LlmClientConfig {

    @Bean
    @Primary
    public RestClient.Builder llmRestClientBuilder() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(95_000);
        return RestClient.builder().requestFactory(factory);
    }
}
