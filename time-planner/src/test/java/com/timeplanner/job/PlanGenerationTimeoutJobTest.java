package com.timeplanner.job;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanGenerationTimeoutJobTest {

    @Mock
    private StudyPlanMapper studyPlanMapper;
    @Mock
    private PlanGenerateService planGenerateService;

    @Test
    @DisplayName("超时判定基于 updated_at，且跳过租约仍存活的计划")
    void timeoutQueryUsesUpdatedAtAndLeaseGuard() {
        when(studyPlanMapper.selectObjs(any())).thenReturn(List.of());

        new PlanGenerationTimeoutJob(studyPlanMapper, planGenerateService, 15).cleanupTimeout();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<QueryWrapper<StudyPlan>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(studyPlanMapper).selectObjs(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql)
                .contains("updated_at")
                .contains("generation_lease_until")
                .doesNotContain("created_at");
        verify(planGenerateService, never()).markFailed(any());
    }

    @Test
    @DisplayName("命中超时计划时逐条置 FAILED")
    void markFailedForEachTimeoutPlan() {
        when(studyPlanMapper.selectObjs(any())).thenReturn(List.of(7L, 8L));

        new PlanGenerationTimeoutJob(studyPlanMapper, planGenerateService, 15).cleanupTimeout();

        verify(planGenerateService).markFailed(7L);
        verify(planGenerateService).markFailed(8L);
    }
}
