package com.timeplanner.plan.service;

import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.plan.dto.RecentDispatchVO;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.service.ReplanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 最近调度结果（学习计划页横幅）单测。
 * Service 层薄封装 Mapper，验证传参与 null 透传；SQL 逻辑（UNION 优先级/LIMIT 1）
 * 由集成测试或真实链路冒烟覆盖。
 */
@ExtendWith(MockitoExtension.class)
class StudyPlanServiceRecentDispatchTest {

    private static final Long USER_ID = 7L;

    @Mock
    private StudyPlanMapper studyPlanMapper;

    @Mock
    private PlanTaskMapper planTaskMapper;

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private PlanGenerateService generateService;

    @Mock
    private PlanTreeService treeService;

    @Mock
    private com.timeplanner.plan.dispatch.DispatchService dispatchService;

    @Mock
    private ReplanService replanService;

    private StudyPlanService service;

    @BeforeEach
    void setUp() {
        service = new StudyPlanService(studyPlanMapper, planTaskMapper, categoryMapper,
                generateService, treeService, dispatchService, replanService, "rule");
    }

    @Test
    @DisplayName("replan_log 命中：返回标题/版本/任务数/时间")
    void returnsReplanRow() {
        RecentDispatchVO row = new RecentDispatchVO();
        row.setPlanTitle("前端进阶计划");
        row.setToVersion(3);
        row.setTaskCount(42);
        row.setCreatedAt(LocalDateTime.of(2026, 12, 1, 9, 30));
        when(studyPlanMapper.selectRecentDispatch(USER_ID)).thenReturn(row);

        RecentDispatchVO vo = service.recentDispatch(USER_ID);

        assertThat(vo).isNotNull();
        assertThat(vo.getPlanTitle()).isEqualTo("前端进阶计划");
        assertThat(vo.getToVersion()).isEqualTo(3);
        assertThat(vo.getTaskCount()).isEqualTo(42);
        assertThat(vo.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 30));
        verify(studyPlanMapper).selectRecentDispatch(USER_ID);
    }

    @Test
    @DisplayName("无 replan_log 且无确认计划：Mapper 返回 null，Service 透传 null")
    void returnsNullWhenNoRow() {
        when(studyPlanMapper.selectRecentDispatch(USER_ID)).thenReturn(null);

        assertThat(service.recentDispatch(USER_ID)).isNull();
        verify(studyPlanMapper).selectRecentDispatch(USER_ID);
    }

    @Test
    @DisplayName("兜底确认计划：taskCount / toVersion 为 null，仅标题与时间有值")
    void fallbackConfirmedPlanHasNullCounts() {
        RecentDispatchVO row = new RecentDispatchVO();
        row.setPlanTitle("考研复习计划");
        row.setToVersion(null);
        row.setTaskCount(null);
        row.setCreatedAt(LocalDateTime.of(2026, 11, 28, 18, 0));
        when(studyPlanMapper.selectRecentDispatch(USER_ID)).thenReturn(row);

        RecentDispatchVO vo = service.recentDispatch(USER_ID);

        assertThat(vo).isNotNull();
        assertThat(vo.getPlanTitle()).isEqualTo("考研复习计划");
        assertThat(vo.getTaskCount()).isNull();
        assertThat(vo.getToVersion()).isNull();
        assertThat(vo.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 11, 28, 18, 0));
    }
}
