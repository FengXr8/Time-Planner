package com.timeplanner.plan.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.dispatch.dto.DispatchResultVO;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanTreeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DispatchService 单元测试（模块 E1）
 * 覆盖空树/截止日/容量兜底/写库投影/重复确认幂等（T15 前半）
 */
@ExtendWith(MockitoExtension.class)
class DispatchServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long PLAN_ID = 1L;

    private final LocalDate today = LocalDate.now();

    @Mock
    private StudyPlanMapper studyPlanMapper;

    @Mock
    private PlanTaskMapper planTaskMapper;

    @Mock
    private PlanTreeService treeService;

    @Mock
    private DailyTaskUpsertMapper upsertMapper;

    @Mock
    private CapacityProvider capacityProvider;

    private DispatchService service;

    @BeforeEach
    void setUp() {
        service = new DispatchService(studyPlanMapper, planTaskMapper, treeService, upsertMapper,
                new GreedyDispatcher(3, 300), List.of(capacityProvider), 1, 0.8);
    }

    @Test
    @DisplayName("确认下发：任务写 DISPENSED + daily_task 投影 + 计划置 CONFIRMED")
    void confirmWritesProjectionAndAdvancesStatus() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1), task(2L, 60, 2))));

        DispatchResultVO result = service.confirmAndDispatch(plan);

        assertThat(result.isNew()).isTrue();
        assertThat(result.dispensedCount()).isEqualTo(2);
        assertThat(result.delayedCount()).isZero();
        assertThat(result.firstDate()).isEqualTo(today.plusDays(1));
        assertThat(result.lastDate()).isEqualTo(today.plusDays(1));

        verify(planTaskMapper, times(2)).updateById(any(PlanTask.class));
        ArgumentCaptor<DailyTask> dailyCaptor = ArgumentCaptor.forClass(DailyTask.class);
        verify(upsertMapper, times(2)).upsertPlanTask(dailyCaptor.capture());
        assertThat(dailyCaptor.getAllValues()).allSatisfy(d -> {
            assertThat(d.getSource()).isEqualTo(DailyTask.SOURCE_PLAN);
            assertThat(d.getStatus()).isEqualTo(DailyTask.STATUS_TODO);
            assertThat(d.getTaskDate()).isEqualTo(today.plusDays(1));
        });

        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
    }

    @Test
    @DisplayName("T15 重复确认：第二次 isNew=false，不新增投影、不推进任务状态")
    void secondConfirmIsIdempotent() {
        StudyPlan draft = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        StudyPlan confirmed = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(draft, confirmed);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchResultVO first = service.confirmAndDispatch(draft);
        assertThat(first.isNew()).isTrue();

        clearInvocations(upsertMapper, planTaskMapper);
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());

        DispatchResultVO second = service.confirmAndDispatch(draft);

        assertThat(second.isNew()).isFalse();
        verify(upsertMapper, never()).upsertPlanTask(any(DailyTask.class));
        verify(planTaskMapper, never()).updateById(any(PlanTask.class));
    }

    @Test
    @DisplayName("空计划树：返回 1010")
    void emptyTreeRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(phase(1)));

        assertThatThrownBy(() -> service.confirmAndDispatch(plan))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1010));
    }

    @Test
    @DisplayName("截止日已过：返回 1012")
    void pastDeadlineRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.minusDays(1));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);

        assertThatThrownBy(() -> service.confirmAndDispatch(plan))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1012));
    }

    @Test
    @DisplayName("容量链全部无法给出结论：返回 1011")
    void unknownCapacityRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(0);

        assertThatThrownBy(() -> service.confirmAndDispatch(plan))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1011));
    }

    // ---------- 内部辅助 ----------

    private StudyPlan plan(String status, LocalDate deadline) {
        StudyPlan plan = new StudyPlan();
        plan.setId(PLAN_ID);
        plan.setUserId(USER_ID);
        plan.setStatus(status);
        plan.setCurrentVersion(1);
        plan.setDeadline(deadline);
        plan.setWeeklyHours(new BigDecimal("10"));
        return plan;
    }

    private PlanTreeService.PhaseWithTasks phase(int seq, PlanTask... tasks) {
        PlanPhase phase = new PlanPhase();
        phase.setSeq(seq);
        return new PlanTreeService.PhaseWithTasks(phase, List.of(tasks));
    }

    private PlanTask task(Long id, int estMinutes, int priority) {
        PlanTask task = new PlanTask();
        task.setId(id);
        task.setPlanId(PLAN_ID);
        task.setVersion(1);
        task.setTitle("任务" + id);
        task.setSubject("科目");
        task.setEstMinutes(estMinutes);
        task.setPriority(priority);
        task.setIsReview(0);
        task.setStatus(PlanTask.STATUS_PENDING);
        return task;
    }
}
