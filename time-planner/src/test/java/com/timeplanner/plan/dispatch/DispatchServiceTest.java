package com.timeplanner.plan.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.plan.dispatch.dto.DispatchPreviewVO;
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
import static org.mockito.ArgumentMatchers.eq;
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
                new GreedyDispatcher(3, 300), new PlanStateMachine(),
                List.of(capacityProvider), 1, 0.8);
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
        verify(planTaskMapper, never()).insert(any(PlanTask.class));
        ArgumentCaptor<DailyTask> dailyCaptor = ArgumentCaptor.forClass(DailyTask.class);
        verify(upsertMapper, times(2)).upsertPlanTask(dailyCaptor.capture());
        List<DailyTask> knowledge = dailyCaptor.getAllValues();
        assertThat(knowledge).allSatisfy(d -> {
            assertThat(d.getSource()).isEqualTo(DailyTask.SOURCE_PLAN);
            assertThat(d.getStatus()).isEqualTo(DailyTask.STATUS_TODO);
            assertThat(d.getTaskDate()).isEqualTo(today.plusDays(1));
        });

        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
    }

    @Test
    @DisplayName("V14 暂停：未完成投影逻辑删除并回 PENDING；已提前完成的投影保留记录")
    void pauseDeletesFutureProjections() {
        StudyPlan confirmed = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(confirmed);
        DailyTask doneProjection = projection(102L, 3L, today.plusDays(2));
        doneProjection.setStatus(DailyTask.STATUS_DONE);
        when(upsertMapper.selectPlanProjectionsFrom(PLAN_ID, today.plusDays(1)))
                .thenReturn(List.of(projection(100L, 1L, today.plusDays(2)),
                        projection(101L, 2L, today.plusDays(3)),
                        doneProjection));

        service.pause(confirmed);

        verify(upsertMapper).logicalDeleteById(100L);
        verify(upsertMapper).logicalDeleteById(101L);
        verify(upsertMapper, never()).logicalDeleteById(102L);
        verify(planTaskMapper).resetToPending(1L);
        verify(planTaskMapper).resetToPending(2L);
        verify(planTaskMapper, never()).resetToPending(3L);

        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_PAUSED);
    }

    @Test
    @DisplayName("V13 DRAFT 直接暂停：返回 1009")
    void pauseDraftRejected() {
        StudyPlan draft = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(draft);

        assertThatThrownBy(() -> service.pause(draft))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
    }

    @Test
    @DisplayName("T16 恢复：重排待排任务并复活其投影")
    void resumeRevivesDeletedProjections() {
        StudyPlan paused = plan(StudyPlan.STATUS_PAUSED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(paused);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchResultVO result = service.resume(paused);

        verify(upsertMapper).revive(eq(1L), any(LocalDate.class));
        verify(upsertMapper, times(1)).revive(anyLong(), any(LocalDate.class));
        verify(planTaskMapper, times(1)).updateById(any(PlanTask.class));
        assertThat(result.dispensedCount()).isEqualTo(1);

        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
    }

    @Test
    @DisplayName("V15 预览：dry-run 不写库，按周分组返回日负荷")
    void previewBuildsWeeklyLoad() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1), task(2L, 60, 2), task(3L, 60, 3))));

        DispatchPreviewVO preview = service.preview(plan);

        assertThat(preview.capPerDay()).isEqualTo(300);
        assertThat(preview.budgetPerDay()).isEqualTo(240);
        assertThat(preview.days()).hasSize(30);
        assertThat(preview.weeks()).isNotEmpty();
        assertThat(preview.predictedDelayedCount()).isZero();
        assertThat(preview.overDeadline()).isFalse();
        assertThat(preview.days().get(0).capMinutes()).isEqualTo(300);
        verify(planTaskMapper, never()).insert(any(PlanTask.class));
        verify(planTaskMapper, never()).updateById(any(PlanTask.class));
        verify(upsertMapper, never()).upsertPlanTask(any(DailyTask.class));
    }

    @Test
    @DisplayName("预览：容量低于单任务时长时预判延期并告警")
    void previewPredictsDelayed() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(2));
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(60);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1), task(2L, 60, 2), task(3L, 60, 3))));

        DispatchPreviewVO preview = service.preview(plan);

        assertThat(preview.predictedDelayedCount()).isEqualTo(1);
        assertThat(preview.predictedDelayedTasks()).hasSize(1);
        assertThat(preview.overDeadline()).isTrue();
        assertThat(preview.capacityWarning()).contains("装不进");
    }

    @Test
    @DisplayName("起始日 TODAY：下发首日落在今天")
    void confirmStartsToday() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchResultVO result = service.confirmAndDispatch(plan, "TODAY");

        assertThat(result.firstDate()).isEqualTo(today);
    }

    @Test
    @DisplayName("预览起始日：TODAY 首日为今天，默认明天")
    void previewStartFromDiffers() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today.plusDays(30));
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchPreviewVO todayPreview = service.preview(plan, "TODAY");
        DispatchPreviewVO tomorrowPreview = service.preview(plan, "TOMORROW");

        assertThat(todayPreview.days().get(0).date()).isEqualTo(today);
        assertThat(tomorrowPreview.days().get(0).date()).isEqualTo(today.plusDays(1));
    }

    @Test
    @DisplayName("V13 CONFIRMED 直接完成：置 COMPLETED，不动任何投影")
    void completeOnlyAdvancesStatus() {
        StudyPlan confirmed = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(confirmed);

        service.complete(confirmed);

        verify(upsertMapper, never()).upsertPlanTask(any(DailyTask.class));
        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_COMPLETED);
    }

    @Test
    @DisplayName("V16 进度：done+dispensed 口径与完成率百分比")
    void progressCounts() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                statusTask(1L, PlanTask.STATUS_DONE, today),
                statusTask(2L, PlanTask.STATUS_DISPENSED, today.plusDays(1)),
                statusTask(3L, PlanTask.STATUS_DELAYED, null),
                statusTask(4L, PlanTask.STATUS_PENDING, null)));

        var vo = service.progress(plan);

        assertThat(vo.totalTasks()).isEqualTo(4);
        assertThat(vo.dispensedCount()).isEqualTo(2);
        assertThat(vo.doneCount()).isEqualTo(1);
        assertThat(vo.delayedCount()).isEqualTo(1);
        assertThat(vo.pendingCount()).isEqualTo(1);
        assertThat(vo.completionRate()).isEqualByComparingTo("50.00");
        assertThat(vo.firstDate()).isEqualTo(today);
        assertThat(vo.lastDate()).isEqualTo(today.plusDays(1));
    }

    @Test
    @DisplayName("进度：nextTaskTitle 取最早未来未完成任务，无则已全部完成/待下发/空")
    void progressNextTaskTitle() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));

        // 1) 有未来未完成：取今天及以后最早的 DISPENSED（过去的 DISPENSED 与 DONE 都不算）
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                titledTask(1L, "过去任务", PlanTask.STATUS_DISPENSED, today.minusDays(1)),
                titledTask(2L, "今天任务", PlanTask.STATUS_DISPENSED, today),
                titledTask(3L, "明天任务", PlanTask.STATUS_DISPENSED, today.plusDays(1)),
                titledTask(4L, "已完成", PlanTask.STATUS_DONE, today)));
        assertThat(service.progress(plan).nextTaskTitle()).isEqualTo("今天任务");

        // 2) 只剩已完成（无未来 DISPENSED，但有已下发记录）→ 已全部完成
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                titledTask(1L, "已完成A", PlanTask.STATUS_DONE, today.minusDays(2)),
                titledTask(2L, "已完成B", PlanTask.STATUS_DONE, today)));
        assertThat(service.progress(plan).nextTaskTitle()).isEqualTo("已全部完成");

        // 3) 无任何已下发任务 → 待下发
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                titledTask(1L, "待排", PlanTask.STATUS_PENDING, null),
                titledTask(2L, "延期", PlanTask.STATUS_DELAYED, null)));
        assertThat(service.progress(plan).nextTaskTitle()).isEqualTo("待下发");

        // 4) 计划无任务 → 其余空（null）
        when(planTaskMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        assertThat(service.progress(plan).nextTaskTitle()).isNull();
    }

    private PlanTask titledTask(Long id, String title, String status, LocalDate date) {
        PlanTask task = statusTask(id, status, date);
        task.setTitle(title);
        return task;
    }

    @Test
    @DisplayName("R3 重新排期：延期任务回待排后重新装填，状态保持 CONFIRMED")
    void redispatchResetsDelayedTasks() {
        StudyPlan confirmed = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(confirmed);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(planTaskMapper.resetDelayedToPending(PLAN_ID, 1)).thenReturn(1);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchResultVO result = service.redispatch(confirmed);

        assertThat(result.isNew()).isTrue();
        assertThat(result.dispensedCount()).isEqualTo(1);
        assertThat(result.firstDate()).isEqualTo(today.plusDays(1));
        verify(planTaskMapper).resetDelayedToPending(PLAN_ID, 1);

        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
    }

    @Test
    @DisplayName("R3 暂停态重新排期：隐含恢复后重排")
    void redispatchOnPausedImpliesResume() {
        StudyPlan paused = plan(StudyPlan.STATUS_PAUSED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(paused);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);
        when(planTaskMapper.resetDelayedToPending(PLAN_ID, 1)).thenReturn(0);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));

        DispatchResultVO result = service.redispatch(paused);

        assertThat(result.dispensedCount()).isEqualTo(1);
        ArgumentCaptor<StudyPlan> planCaptor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(planCaptor.capture());
        assertThat(planCaptor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
    }

    @Test
    @DisplayName("R5 恢复：已提前完成任务的容量占用参与装填，避免同日叠车")
    void resumeSeedsCapacityWithRevivedUsage() {
        StudyPlan paused = plan(StudyPlan.STATUS_PAUSED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(paused);
        when(capacityProvider.capOf(anyLong(), any(StudyPlan.class), any(LocalDate.class))).thenReturn(60);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(
                phase(1, task(1L, 60, 1))));
        DailyTaskUpsertMapper.DayUsageRow occupied = new DailyTaskUpsertMapper.DayUsageRow();
        occupied.setDate(today.plusDays(1));
        occupied.setMinutes(60);
        when(upsertMapper.selectActiveUsage(PLAN_ID, 1, today.plusDays(1)))
                .thenReturn(List.of(occupied));

        DispatchResultVO result = service.resume(paused);

        // 明天已被占满，新知只能落到后天
        assertThat(result.firstDate()).isEqualTo(today.plusDays(2));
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
    @DisplayName("R1 暂停中确认：返回 1009，不产生下发数据")
    void confirmOnPausedRejected() {
        StudyPlan paused = plan(StudyPlan.STATUS_PAUSED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(paused);

        assertThatThrownBy(() -> service.confirmAndDispatch(paused))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
        verify(upsertMapper, never()).upsertPlanTask(any(DailyTask.class));
    }

    @Test
    @DisplayName("R1 已完成计划确认：返回 1009，不再是假下发")
    void confirmOnCompletedRejected() {
        StudyPlan completed = plan(StudyPlan.STATUS_COMPLETED, today.plusDays(30));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(completed);

        assertThatThrownBy(() -> service.confirmAndDispatch(completed))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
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
    @DisplayName("截止日为今天：确认下发返回 1012")
    void todayDeadlineRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today);
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);

        assertThatThrownBy(() -> service.confirmAndDispatch(plan))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1012));
    }

    @Test
    @DisplayName("截止日为今天：预览返回 1012")
    void previewTodayDeadlineRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_DRAFT, today);

        assertThatThrownBy(() -> service.preview(plan, "TODAY"))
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

    private PlanTask statusTask(Long id, String status, LocalDate date) {
        PlanTask task = new PlanTask();
        task.setId(id);
        task.setPlanId(PLAN_ID);
        task.setVersion(1);
        task.setStatus(status);
        task.setDispensedDate(date);
        return task;
    }

    private DailyTask projection(Long id, Long planTaskId, LocalDate date) {
        DailyTask task = new DailyTask();
        task.setId(id);
        task.setUserId(USER_ID);
        task.setTaskDate(date);
        task.setPlanTaskId(planTaskId);
        return task;
    }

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
        task.setStatus(PlanTask.STATUS_PENDING);
        return task;
    }
}
