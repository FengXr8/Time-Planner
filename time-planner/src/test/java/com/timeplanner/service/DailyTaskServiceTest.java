package com.timeplanner.service;

import com.timeplanner.common.BizException;
import com.timeplanner.dto.DailyDayStatVO;
import com.timeplanner.dto.DailyStatsVO;
import com.timeplanner.dto.DailyTaskRequest;
import com.timeplanner.dto.DailyTaskVO;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.mapper.DailyTaskMapper;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 每日清单服务单元测试（Mockito，不依赖数据库）
 * 重点覆盖：
 *  - 任务变更后必须在同一事务内触发统计重算（这里验证调用日期）
 *  - PLAN 任务只读：改内容/删除返回 1008，状态可变
 *  - 跨用户越权返回 1006
 *  - 状态机与 completed_at 写入/清空
 *  - stats 组装近 7 天历史
 */
@ExtendWith(MockitoExtension.class)
class DailyTaskServiceTest {

    private static final Long USER_ID = 1L;
    private final LocalDate today = LocalDate.now();
    private final LocalDate d1 = today.minusDays(1);
    private final LocalDate d2 = today.minusDays(2);

    @Mock
    private DailyTaskMapper dailyTaskMapper;

    @Mock
    private CheckinStatService checkinStatService;

    @Mock
    private PlanTaskMapper planTaskMapper;

    @InjectMocks
    private DailyTaskService service;

    @Test
    @DisplayName("新增手工任务：补齐默认值、写库并触发当日重算")
    void createManualTask() {
        DailyTaskRequest req = request(today, "  复习英语  ");
        when(dailyTaskMapper.insert(any(DailyTask.class))).thenAnswer(inv -> {
            DailyTask task = inv.getArgument(0);
            task.setId(10L);
            return 1;
        });

        DailyTaskVO vo = service.create(USER_ID, req);

        ArgumentCaptor<DailyTask> captor = ArgumentCaptor.forClass(DailyTask.class);
        verify(dailyTaskMapper).insert(captor.capture());
        DailyTask saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getSource()).isEqualTo(DailyTask.SOURCE_MANUAL);
        assertThat(saved.getPlanTaskId()).isNull();
        assertThat(saved.getStatus()).isEqualTo(DailyTask.STATUS_TODO);
        assertThat(saved.getTitle()).isEqualTo("复习英语");
        assertThat(saved.getSortOrder()).isZero();
        assertThat(vo.getId()).isEqualTo(10L);
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("修改 PLAN 任务内容：返回 1008，且不写库、不重算")
    void updatePlanTaskRejected() {
        DailyTask plan = task(11L, USER_ID, today, DailyTask.SOURCE_PLAN);
        when(dailyTaskMapper.selectById(11L)).thenReturn(plan);

        assertThatThrownBy(() -> service.update(USER_ID, 11L, request(today, "改名")))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1008));

        verify(dailyTaskMapper, never()).updateById(any(DailyTask.class));
        verify(checkinStatService, never()).recalcRange(any(), any());
    }

    @Test
    @DisplayName("修改 MANUAL 任务并改日期：从较早日期开始重算")
    void updateManualTaskDateShiftRecalcFromEarlierDate() {
        DailyTask manual = task(12L, USER_ID, d1, DailyTask.SOURCE_MANUAL);
        manual.setSortOrder(5);
        when(dailyTaskMapper.selectById(12L)).thenReturn(manual);

        DailyTaskRequest req = request(d2, "  新标题  ");
        req.setSortOrder(null);
        service.update(USER_ID, 12L, req);

        verify(dailyTaskMapper).updateById(manual);
        assertThat(manual.getTaskDate()).isEqualTo(d2);
        assertThat(manual.getTitle()).isEqualTo("新标题");
        assertThat(manual.getSortOrder()).isEqualTo(5);
        verify(checkinStatService).recalcRange(USER_ID, d2);
    }

    @Test
    @DisplayName("删除 PLAN 任务：返回 1008")
    void deletePlanTaskRejected() {
        DailyTask plan = task(13L, USER_ID, today, DailyTask.SOURCE_PLAN);
        when(dailyTaskMapper.selectById(13L)).thenReturn(plan);

        assertThatThrownBy(() -> service.delete(USER_ID, 13L))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1008));

        verify(dailyTaskMapper, never()).deleteById(any(Long.class));
        verify(checkinStatService, never()).recalcRange(any(), any());
    }

    @Test
    @DisplayName("删除 MANUAL 任务：删除并触发当日重算")
    void deleteManualTask() {
        DailyTask manual = task(14L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        when(dailyTaskMapper.selectById(14L)).thenReturn(manual);

        service.delete(USER_ID, 14L);

        verify(dailyTaskMapper).deleteById(14L);
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("非法状态：返回 1009")
    void invalidStatusRejected() {
        DailyTask task = task(15L, USER_ID, today, DailyTask.SOURCE_MANUAL);

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(USER_ID, 15L, "UNKNOWN"));
        assertThat(ex.getCode()).isEqualTo(1009);
    }

    @Test
    @DisplayName("状态机：进入 DONE 写 completed_at，离开 DONE 清空")
    void statusMachineMaintainsCompletedAt() {
        DailyTask task = task(16L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        when(dailyTaskMapper.selectById(16L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(any(), any(), any(), any())).thenReturn(1);

        service.changeStatus(USER_ID, 16L, DailyTask.STATUS_DONE);
        assertThat(task.getCompletedAt()).isNotNull();

        service.changeStatus(USER_ID, 16L, DailyTask.STATUS_TODO);
        assertThat(task.getCompletedAt()).isNull();

        // 两次状态变更都在同一事务内触发当日重算
        verify(checkinStatService, times(2)).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("T19 打卡回流：DONE→plan_task DONE；撤销/SKIPPED→DISPENSED")
    void planTaskStatusFeedback() {
        DailyTask task = task(18L, USER_ID, today, DailyTask.SOURCE_PLAN);
        task.setPlanTaskId(50L);
        PlanTask planTask = planTask(50L, PlanTask.STATUS_DISPENSED);
        when(dailyTaskMapper.selectById(18L)).thenReturn(task);
        when(planTaskMapper.selectById(50L)).thenReturn(planTask);
        when(dailyTaskMapper.updateActiveStatus(any(), any(), any(), any())).thenReturn(1);

        service.changeStatus(USER_ID, 18L, DailyTask.STATUS_DONE);
        verify(planTaskMapper).updateStatusByDailyTask(50L, PlanTask.STATUS_DONE);

        service.changeStatus(USER_ID, 18L, DailyTask.STATUS_TODO);
        verify(planTaskMapper).updateStatusByDailyTask(50L, PlanTask.STATUS_DISPENSED);

        service.changeStatus(USER_ID, 18L, DailyTask.STATUS_SKIPPED);
        verify(planTaskMapper, times(2)).updateStatusByDailyTask(50L, PlanTask.STATUS_DISPENSED);
    }

    @Test
    @DisplayName("D2#9 回归：历史版本 ARCHIVED 任务不被每日清单状态改回活动状态")
    void archivedPlanTaskIsNotReactivatedByFeedback() {
        DailyTask task = task(20L, USER_ID, today, DailyTask.SOURCE_PLAN);
        task.setPlanTaskId(51L);
        when(dailyTaskMapper.selectById(20L)).thenReturn(task);
        when(planTaskMapper.selectById(51L)).thenReturn(planTask(51L, PlanTask.STATUS_ARCHIVED));
        when(dailyTaskMapper.updateActiveStatus(any(), any(), any(), any())).thenReturn(1);

        service.changeStatus(USER_ID, 20L, DailyTask.STATUS_DONE);

        verify(planTaskMapper, never()).updateStatusByDailyTask(any(), any());
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("T19 手工任务不回写 plan_task")
    void manualTaskDoesNotFeedback() {
        DailyTask task = task(19L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        when(dailyTaskMapper.selectById(19L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(any(), any(), any(), any())).thenReturn(1);

        service.changeStatus(USER_ID, 19L, DailyTask.STATUS_DONE);

        verify(planTaskMapper, never()).updateStatusByDailyTask(any(), any());
    }

    @Test
    @DisplayName("跨用户访问：返回 1006")
    void crossUserRejected() {
        DailyTask other = task(17L, 99L, today, DailyTask.SOURCE_MANUAL);
        when(dailyTaskMapper.selectById(17L)).thenReturn(other);

        BizException ex = assertThrows(BizException.class,
                () -> service.changeStatus(USER_ID, 17L, DailyTask.STATUS_DONE));
        assertThat(ex.getCode()).isEqualTo(1006);
    }

    @Test
    @DisplayName("stats：今日取实时快照，近 7 天按日期升序")
    void statsBuildsSevenDayHistory() {
        DailyDayStatVO todayStat = dayStat(today, 2, 2, true);
        when(checkinStatService.computeDayStat(USER_ID, today)).thenReturn(todayStat);
        when(checkinStatService.currentStreak(USER_ID, today)).thenReturn(3);
        for (int i = 6; i >= 1; i--) {
            LocalDate past = today.minusDays(i);
            when(checkinStatService.storedDayStat(USER_ID, past)).thenReturn(dayStat(past, 0, 0, false));
        }

        DailyStatsVO vo = service.stats(USER_ID, today);

        assertThat(vo.getTodayStats()).isSameAs(todayStat);
        assertThat(vo.getCurrentStreak()).isEqualTo(3);
        List<DailyDayStatVO> history = vo.getHistory();
        assertThat(history).hasSize(7);
        assertThat(history.get(0).getDate()).isEqualTo(today.minusDays(6));
        assertThat(history.get(6).getDate()).isEqualTo(today);
        assertThat(history.get(6)).isSameAs(todayStat);
    }

    // ---------- 内部辅助 ----------

    private DailyTaskRequest request(LocalDate date, String title) {
        DailyTaskRequest req = new DailyTaskRequest();
        req.setTaskDate(date);
        req.setTitle(title);
        req.setEstMinutes(30);
        req.setPriority(2);
        return req;
    }

    private DailyTask task(Long id, Long userId, LocalDate date, String source) {
        DailyTask task = new DailyTask();
        task.setId(id);
        task.setUserId(userId);
        task.setTaskDate(date);
        task.setTitle("task");
        task.setSource(source);
        task.setStatus(DailyTask.STATUS_TODO);
        task.setSortOrder(0);
        return task;
    }

    private PlanTask planTask(Long id, String status) {
        PlanTask planTask = new PlanTask();
        planTask.setId(id);
        planTask.setStatus(status);
        return planTask;
    }

    private DailyDayStatVO dayStat(LocalDate date, int total, int done, boolean success) {
        DailyDayStatVO vo = new DailyDayStatVO();
        vo.setDate(date);
        vo.setTotal(total);
        vo.setDone(done);
        vo.setSkipped(0);
        vo.setCompletionRate(total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(done * 100L / total));
        vo.setSuccess(success);
        return vo;
    }
}
