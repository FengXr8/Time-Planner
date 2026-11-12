package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.timeplanner.plan.entity.LlmCallLog;
import com.timeplanner.plan.mapper.LlmCallLogMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模块 G LLM 调用日志查询单元测试（Mockito，不依赖数据库）
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LlmCallLogServiceTest {

    @Mock
    private LlmCallLogMapper logMapper;

    @InjectMocks
    private LlmCallLogService service;

    @Test
    @DisplayName("page：无筛选条件时只按 id 倒序，page/size 正确传入")
    void page_noFilters() {
        when(logMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 20));

        service.page(1, 20, null, null, null, null);

        ArgumentCaptor<Page<LlmCallLog>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(logMapper).selectPage(pageCaptor.capture(), any());
        assertThat(pageCaptor.getValue().getCurrent()).isEqualTo(1);
        assertThat(pageCaptor.getValue().getSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("page：传入 scene 筛选时 QueryWrapper 包含 scene 条件")
    void page_withSceneFilter() {
        when(logMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 20));

        service.page(2, 10, "EXAM", null, null, null);

        ArgumentCaptor<QueryWrapper<LlmCallLog>> qwCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(logMapper).selectPage(any(), qwCaptor.capture());
        // 验证 SQL 片段包含 scene 条件
        assertThat(qwCaptor.getValue().getCustomSqlSegment()).contains("scene");
    }

    @Test
    @DisplayName("page：传入 parseSuccess 与 finalSource 筛选")
    void page_withMultipleFilters() {
        when(logMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 20));

        service.page(1, 20, "SKILL", 66L, 1, "LLM");

        ArgumentCaptor<QueryWrapper<LlmCallLog>> qwCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(logMapper).selectPage(any(), qwCaptor.capture());
        String sql = qwCaptor.getValue().getCustomSqlSegment();
        assertThat(sql).contains("scene");
        assertThat(sql).contains("plan_id");
        assertThat(sql).contains("parse_success");
        assertThat(sql).contains("final_source");
    }
}
