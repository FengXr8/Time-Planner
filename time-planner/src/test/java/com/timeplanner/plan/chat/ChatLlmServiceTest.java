package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.llm.HoursExtraction;
import com.timeplanner.plan.chat.llm.SubjectsInference;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.mapper.PromptTemplateMapper;
import com.timeplanner.plan.service.LlmCallLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 参与点①②的降级与解析（《B1 方案》§9 ChatLlmServiceTest）
 * 用可覆写的 invoke 替身代替真实网络，不依赖 DeepSeek。
 */
class ChatLlmServiceTest {

    @SuppressWarnings("unchecked")
    private static <T> QueryWrapper<T> anyQueryWrapper() {
        return (QueryWrapper<T>) any(QueryWrapper.class);
    }

    private PromptTemplateMapper templateMapper;
    private LlmCallLogService logService;

    @BeforeEach
    void setUp() {
        templateMapper = mock(PromptTemplateMapper.class);
        logService = mock(LlmCallLogService.class);
    }

    /** 固定返回某段文本的替身 */
    private ChatLlmService service(String output, boolean enabled, int timeout) {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.build()).thenReturn(mock(ChatClient.class));
        return new ChatLlmService(builder, templateMapper, logService,
                new ObjectMapper(), enabled, timeout, 1) {
            @Override
            protected ChatResponse invoke(String prompt) {
                return response(output);
            }
        };
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static PromptTemplate template(String code, String text) {
        PromptTemplate t = new PromptTemplate();
        t.setId(7L);
        t.setCode(code);
        t.setVersion(1);
        t.setScene("CHAT_EXTRACT");
        t.setTemplateText(text);
        t.setIsActive(1);
        return t;
    }

    @Test
    @DisplayName("科目推断：JSON 正常返回并去掉候选中的空白")
    void inferSubjects() {
        when(templateMapper.selectOne(anyQueryWrapper())).thenReturn(template("CHAT_SUBJECT_INFER", "科目 {goalType} {goalTitle}"));

        SubjectsInference r = service("{\"subjects\":[\" 英语 \",\"数学（一）\"],\"basis\":\"考研常见\"}", true, 3)
                .inferSubjects(1L, "EXAM", "考研", "华南师大数学");

        assertNotNull(r);
        assertEquals(List.of("英语", "数学（一）"), r.subjects());
        assertEquals("考研常见", r.basis());
    }

    @Test
    @DisplayName("输出带代码块包裹也能解析（截取首尾大括号）")
    void fencedJson() {
        when(templateMapper.selectOne(anyQueryWrapper())).thenReturn(template("CHAT_HOURS_EXTRACT", "{userText}"));
        HoursExtraction r = service("```json\n{\"amount\":2,\"unit\":\"DAY\"}\n```", true, 3)
                .extractHours(1L, "每天两小时");

        assertNotNull(r);
        assertEquals(new BigDecimal("2"), r.amount());
        assertEquals("DAY", r.unit());
    }

    @Test
    @DisplayName("首次非法、重试成功：留痕两次，结果可用")
    void retryThenSuccess() {
        when(templateMapper.selectOne(anyQueryWrapper())).thenReturn(template("CHAT_HOURS_EXTRACT", "{userText}"));
        AtomicInteger calls = new AtomicInteger();
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.build()).thenReturn(mock(ChatClient.class));
        ChatLlmService svc = new ChatLlmService(builder, templateMapper, logService,
                new ObjectMapper(), true, 3, 1) {
            @Override
            protected ChatResponse invoke(String prompt) {
                return response(calls.incrementAndGet() == 1 ? "我不知道" : "{\"amount\":14,\"unit\":\"WEEK\"}");
            }
        };

        HoursExtraction r = svc.extractHours(1L, "每周14小时");

        assertNotNull(r);
        assertEquals("WEEK", r.unit());
        verify(logService, times(2)).record(anyLong(), isNull(), anyLong(), anyString(), anyInt(),
                any(), any(), anyInt(), any(), anyBoolean(), any(), any());
    }

    @Test
    @DisplayName("始终非法 → 返回 null（会话走模板降级，不抛异常）")
    void alwaysInvalid() {
        when(templateMapper.selectOne(anyQueryWrapper())).thenReturn(template("CHAT_SUBJECT_INFER", "{goalDetail}"));
        SubjectsInference r = service("抱歉，我无法处理", true, 3)
                .inferSubjects(1L, "EXAM", "考研", "数学");

        assertNull(r);
    }

    @Test
    @DisplayName("llm-enabled=false：直接降级，不查模板不调模型")
    void disabled() {
        SubjectsInference r = service("{\"subjects\":[\"英语\"]}", false, 3)
                .inferSubjects(1L, "EXAM", "考研", "数学");

        assertNull(r);
        verify(templateMapper, never()).selectOne(anyQueryWrapper());
        verify(logService, never()).record(anyLong(), any(), any(), anyString(), anyInt(),
                any(), any(), anyInt(), any(), anyBoolean(), any(), any());
    }

    @Test
    @DisplayName("模板缺失：降级并留痕，不静默")
    void templateMissing() {
        when(templateMapper.selectOne(anyQueryWrapper())).thenReturn(null);

        assertNull(service("{\"subjects\":[\"英语\"]}", true, 3)
                .inferSubjects(1L, "EXAM", "考研", "数学"));
        verify(logService).record(eq(1L), isNull(), isNull(), eq("CHAT_INFER"), eq(0),
                isNull(), isNull(), eq(0), isNull(), eq(false), isNull(), anyString());
    }
}
