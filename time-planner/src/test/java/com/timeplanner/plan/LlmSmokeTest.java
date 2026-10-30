package com.timeplanner.plan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * DeepSeek 连通性冒烟测试（模块 D 第 1 步验收用，永久保留）。
 * 仅在环境变量 DEEPSEEK_API_KEY 存在时执行，无 key 自动跳过，不影响离线 CI。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = ".+")
class LlmSmokeTest {

    @Autowired
    private ChatModel chatModel;

    @Test
    void helloDeepSeek() {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model("deepseek-v4-flash")
                .temperature(0.1)
                .maxTokens(64)
                .build();
        String content = chatModel.call(new Prompt("只回复两个字：你好", options))
                .getResult().getOutput().getText();
        assertNotNull(content);
        assertFalse(content.isBlank());
        System.out.println("[LlmSmokeTest] DeepSeek 响应: " + content);
    }
}
