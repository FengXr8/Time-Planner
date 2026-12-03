package com.timeplanner.service;

import com.timeplanner.common.BizException;
import com.timeplanner.dto.CheckinMonthSummaryVO;
import com.timeplanner.dto.DailyDayStatVO;
import com.timeplanner.dto.DailyStatsVO;
import com.timeplanner.dto.DailyTaskRequest;
import com.timeplanner.dto.DailyTaskVO;
import com.timeplanner.entity.CheckinStat;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.entity.DailyTaskSegment;
import com.timeplanner.mapper.CheckinStatMapper;
import com.timeplanner.mapper.DailyTaskMapper;
import com.timeplanner.mapper.DailyTaskSegmentMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
    private DailyTaskSegmentMapper segmentMapper;

    @Mock
    private CheckinStatService checkinStatService;

    @Mock
    private PlanTaskMapper planTaskMapper;

    @Mock
    private CheckinStatMapper checkinStatMapper;

    @Mock
    private TimeBlockMapper timeBlockMapper;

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
        // SKIPPED 分支不再调 planTaskMapper（只调 DONE 一次、TODO 一次 DISPENSED）
        verify(planTaskMapper, times(1)).updateStatusByDailyTask(50L, PlanTask.STATUS_DISPENSED);
        verify(planTaskMapper, times(1)).updateStatusByDailyTask(50L, PlanTask.STATUS_DONE);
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

    // ==============================================================
    // 新版拆分（主任务 + daily_task_segment）
    // ==============================================================

    @Test
    @DisplayName("拆分成功：插入 N 段，主任务 estMinutes 不变，返回带 segments 的 VO")
    void splitInsertsSegmentsKeepsMainEst() {
        DailyTask task = task(100L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(100L)).thenReturn(task);
        when(segmentMapper.selectCount(any())).thenReturn(0L); // 尚未拆分
        when(dailyTaskMapper.updateActiveStatus(anyLong(), anyLong(), any(), any())).thenReturn(1);

        List<Integer> minutes = List.of(25, 35);
        DailyTaskVO vo = service.split(USER_ID, 100L, minutes);

        // 主任务 estMinutes 不变（不是旧版的 25）
        assertThat(task.getEstMinutes()).isEqualTo(60);
        // 插入了 2 段
        ArgumentCaptor<DailyTaskSegment> segCaptor = ArgumentCaptor.forClass(DailyTaskSegment.class);
        verify(segmentMapper, times(2)).insert(segCaptor.capture());
        List<DailyTaskSegment> inserted = segCaptor.getAllValues();
        assertThat(inserted).hasSize(2);
        assertThat(inserted.get(0).getSeq()).isEqualTo(1);
        assertThat(inserted.get(0).getEstMinutes()).isEqualTo(25);
        assertThat(inserted.get(0).getStatus()).isEqualTo(DailyTaskSegment.STATUS_TODO);
        assertThat(inserted.get(1).getSeq()).isEqualTo(2);
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("校验失败：合计不等于任务时长 → 1013")
    void splitRejectsUnequalTotal() {
        DailyTask task = task(101L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(101L)).thenReturn(task);

        BizException ex = assertThrows(BizException.class,
                () -> service.split(USER_ID, 101L, List.of(20, 25)));
        assertThat(ex.getCode()).isEqualTo(1013);
        verify(segmentMapper, never()).insert(any(DailyTaskSegment.class));
    }

    @Test
    @DisplayName("校验失败：段数 < 2 / 某段 < 10 / 任务 < 20 → 1013")
    void splitRejectsBadSegments() {
        DailyTask task = task(102L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(40);
        when(dailyTaskMapper.selectById(102L)).thenReturn(task);

        assertThatThrownBy(() -> service.split(USER_ID, 102L, List.of(40)))
                .isInstanceOf(BizException.class).satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1013));

        assertThatThrownBy(() -> service.split(USER_ID, 102L, List.of(50, 10, 10))) // 合计变了会被合计校验拦
                .isInstanceOf(BizException.class);

        task.setEstMinutes(15);
        assertThatThrownBy(() -> service.split(USER_ID, 102L, List.of(10, 5)))
                .isInstanceOf(BizException.class).satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1013));
    }

    @Test
    @DisplayName("PLAN 任务拆分 → 1008")
    void splitRejectsPlanTask() {
        DailyTask plan = task(103L, USER_ID, today, DailyTask.SOURCE_PLAN);
        plan.setEstMinutes(60);
        when(dailyTaskMapper.selectById(103L)).thenReturn(plan);

        BizException ex = assertThrows(BizException.class,
                () -> service.split(USER_ID, 103L, List.of(30, 30)));
        assertThat(ex.getCode()).isEqualTo(1008);
    }

    @Test
    @DisplayName("已拆分任务再拆 → 1013")
    void splitRejectsAlreadySegmented() {
        DailyTask task = task(104L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(104L)).thenReturn(task);
        when(segmentMapper.selectCount(any())).thenReturn(2L); // 已拆分

        BizException ex = assertThrows(BizException.class,
                () -> service.split(USER_ID, 104L, List.of(30, 30)));
        assertThat(ex.getCode()).isEqualTo(1013);
    }

    @Test
    @DisplayName("I4 状态推导：最后一段置 DONE → 主任务变 DONE 且触发 recalcRange；撤销后回到 TODO")
    void segmentStatusChangeDerivesParentStatus() {
        DailyTask task = task(105L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(105L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(anyLong(), anyLong(), any(), any())).thenReturn(1);

        DailyTaskSegment seg = segment(1L, 105L, 1, 30, DailyTaskSegment.STATUS_TODO, null);
        when(segmentMapper.selectById(1L)).thenReturn(seg);

        // 第一次：全 TODO
        when(segmentMapper.selectList(any())).thenReturn(List.of(
                segment(1L, 105L, 1, 30, DailyTaskSegment.STATUS_TODO, null),
                segment(2L, 105L, 2, 30, DailyTaskSegment.STATUS_TODO, null)
        ));
        service.changeSegmentStatus(USER_ID, 105L, 1L, DailyTaskSegment.STATUS_DONE);
        // 主任务仍应为 TODO（只完成了一段）
        verify(dailyTaskMapper).updateActiveStatus(105L, USER_ID, DailyTask.STATUS_TODO, null);

        // 第二次：两段都 DONE
        when(segmentMapper.selectList(any())).thenReturn(List.of(
                segment(1L, 105L, 1, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now()),
                segment(2L, 105L, 2, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now())
        ));
        // changeSegmentStatus 内部 syncParentStatus 后会再 getOwned 拿最新 task，需要重 stub
        when(dailyTaskMapper.selectById(105L)).thenReturn(task);
        DailyTaskSegment seg2 = segment(2L, 105L, 2, 30, DailyTaskSegment.STATUS_TODO, null);
        when(segmentMapper.selectById(2L)).thenReturn(seg2);
        service.changeSegmentStatus(USER_ID, 105L, 2L, DailyTaskSegment.STATUS_DONE);
        verify(dailyTaskMapper).updateActiveStatus(eq(105L), eq(USER_ID), eq(DailyTask.STATUS_DONE), any(LocalDateTime.class));

        // recalcRange 每次都被调用
        verify(checkinStatService, times(2)).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("I5 级联：主任务置 DONE → 全分段 DONE；主任务原 SKIPPED 置 TODO → 分段不动只重新推导")
    void changeStatusCascadesSegments() {
        DailyTask task = task(106L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        task.setStatus(DailyTask.STATUS_SKIPPED);
        when(dailyTaskMapper.selectById(106L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(anyLong(), anyLong(), any(), any())).thenReturn(1);
        when(segmentMapper.selectCount(any())).thenReturn(2L);

        // SKIPPED → TODO（取消跳过）：分段不动，按 I4 重新推导
        when(segmentMapper.selectList(any())).thenReturn(List.of(
                segment(1L, 106L, 1, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now()),
                segment(2L, 106L, 2, 30, DailyTaskSegment.STATUS_TODO, null)
        ));
        service.changeStatus(USER_ID, 106L, DailyTask.STATUS_TODO);
        // 不应调 segmentMapper.update
        verify(segmentMapper, never()).update(any(), any());
        // 但 syncParentStatus 会调 updateActiveStatus（第二次 sync）
        // 第一次 updateActiveStatus 是 TODO；第二次 syncParentStatus 因有一段未完成 → TODO
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("I5 级联：主任务置 DONE → 全分段置 DONE")
    void changeStatusDoneCascadesSegments() {
        DailyTask task = task(107L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        task.setStatus(DailyTask.STATUS_TODO);
        when(dailyTaskMapper.selectById(107L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(anyLong(), anyLong(), any(), any())).thenReturn(1);
        when(segmentMapper.selectCount(any())).thenReturn(2L);

        service.changeStatus(USER_ID, 107L, DailyTask.STATUS_DONE);

        verify(segmentMapper).update(any(), any());
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("调整拆分：存在已完成分段 → 1013")
    void adjustRejectsWhenAnySegmentDone() {
        DailyTask task = task(108L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(108L)).thenReturn(task);
        // 注意：adjustSplit 内部调 loadSegments 而非 hasSegments，所以不 stub selectCount
        when(segmentMapper.selectList(any())).thenReturn(List.of(
                segment(1L, 108L, 1, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now()),
                segment(2L, 108L, 2, 30, DailyTaskSegment.STATUS_TODO, null)
        ));

        BizException ex = assertThrows(BizException.class,
                () -> service.adjustSplit(USER_ID, 108L, List.of(25, 35)));
        assertThat(ex.getCode()).isEqualTo(1013);
    }

    @Test
    @DisplayName("取消拆分：物理删除分段；全分段 DONE → 主任务 DONE；否则 TODO")
    void mergeDeletesSegmentsAndDerivesParent() {
        DailyTask task = task(109L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(109L)).thenReturn(task);
        when(dailyTaskMapper.updateActiveStatus(anyLong(), anyLong(), any(), any())).thenReturn(1);

        List<DailyTaskSegment> allDone = List.of(
                segment(1L, 109L, 1, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now()),
                segment(2L, 109L, 2, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now())
        );
        when(segmentMapper.selectList(any())).thenReturn(allDone);

        service.mergeSplit(USER_ID, 109L);

        verify(segmentMapper).delete(any());
        ArgumentCaptor<LocalDateTime> completedAtCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(dailyTaskMapper).updateActiveStatus(anyLong(), anyLong(),
                org.mockito.ArgumentMatchers.eq(DailyTask.STATUS_DONE), completedAtCaptor.capture());
        assertThat(completedAtCaptor.getValue()).isNotNull();
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("已拆分任务 shorten → 1013")
    void shortenRejectsSegmented() {
        DailyTask task = task(110L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        task.setEstMinutes(60);
        when(dailyTaskMapper.selectById(110L)).thenReturn(task);
        when(segmentMapper.selectCount(any())).thenReturn(2L);

        BizException ex = assertThrows(BizException.class,
                () -> service.shorten(USER_ID, 110L, 40));
        assertThat(ex.getCode()).isEqualTo(1013);
    }

    @Test
    @DisplayName("删除主任务 → 分段一并物理删除")
    void deleteMainTaskCascadesSegments() {
        DailyTask task = task(111L, USER_ID, today, DailyTask.SOURCE_MANUAL);
        when(dailyTaskMapper.selectById(111L)).thenReturn(task);

        service.delete(USER_ID, 111L);

        verify(segmentMapper).delete(any());
        verify(dailyTaskMapper).deleteById(111L);
        verify(checkinStatService).recalcRange(USER_ID, today);
    }

    @Test
    @DisplayName("单段打卡：非法 status → 1009；分段不属该任务 → 1006")
    void segmentStatusRejectsIllegalOrAlien() {
        // 归属校验：segment.taskId=777，接口传 id=112 → 1006
        DailyTaskSegment seg = segment(99L, 777L, 1, 30, DailyTaskSegment.STATUS_TODO, null);
        when(segmentMapper.selectById(99L)).thenReturn(seg);
        BizException ex = assertThrows(BizException.class,
                () -> service.changeSegmentStatus(USER_ID, 112L, 99L, DailyTaskSegment.STATUS_DONE));
        assertThat(ex.getCode()).isEqualTo(1006);

        // 非法 status → 1009（在 status 校验层就抛，不会走到 selectById）
        BizException ex2 = assertThrows(BizException.class,
                () -> service.changeSegmentStatus(USER_ID, 112L, 100L, "UNKNOWN"));
        assertThat(ex2.getCode()).isEqualTo(1009);
    }

    @Test
    @DisplayName("list 返回带 segments 的主任务；未拆分为空列表")
    void listFillsSegmentsBatch() {
        DailyTaskVO t1 = new DailyTaskVO();
        t1.setId(113L);
        t1.setEstMinutes(60);
        DailyTaskVO t2 = new DailyTaskVO();
        t2.setId(114L);
        t2.setEstMinutes(40);
        when(dailyTaskMapper.listByDate(USER_ID, today)).thenReturn(List.of(t1, t2));
        when(segmentMapper.selectList(any())).thenReturn(List.of(
                segment(1L, 113L, 1, 30, DailyTaskSegment.STATUS_DONE, LocalDateTime.now()),
                segment(2L, 113L, 2, 30, DailyTaskSegment.STATUS_TODO, null)
        ));

        List<DailyTaskVO> list = service.list(USER_ID, today);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).getSegments()).hasSize(2);
        assertThat(list.get(1).getSegments()).isEmpty();
    }

    // ==============================================================
    // 打卡热力日历 checkin-summary
    // ==============================================================

    @Test
    @DisplayName("热力档位边界：done=0 → 0；49.99 → 1；50 → 2；99.99 → 2；100 → 3")
    void checkinSummaryLevelBoundaries() {
        LocalDate base = LocalDate.of(2026, 12, 1);
        when(checkinStatMapper.selectMonthStats(USER_ID, base.withDayOfMonth(1), base.withDayOfMonth(31)))
                .thenReturn(List.of(
                        stat(base, 2, 0, "0.00", 0),
                        stat(base.plusDays(1), 2, 1, "49.99", 0),
                        stat(base.plusDays(2), 2, 1, "50.00", 0),
                        stat(base.plusDays(3), 2, 1, "99.99", 0),
                        stat(base.plusDays(4), 2, 2, "100.00", 1)
                ));
        when(checkinStatMapper.selectMaxStreakEver(USER_ID)).thenReturn(5);
        when(timeBlockMapper.selectTotalMinutes(USER_ID)).thenReturn(120);

        CheckinMonthSummaryVO vo = service.checkinSummary(USER_ID, "2026-12");

        List<Integer> levels = vo.getDays().stream()
                .map(CheckinMonthSummaryVO.DaySummary::getLevel).toList();
        assertThat(levels).containsExactly(0, 1, 2, 2, 3);
        assertThat(vo.getDays().get(0).getCompletionRate()).isEqualByComparingTo("0.00");
        verify(timeBlockMapper).selectTotalMinutes(USER_ID);
    }

    @Test
    @DisplayName("checkinDays 只数 done_count>0；longestStreak 取全历史 max；totalMinutes 取聚合值")
    void checkinSummaryAggregates() {
        LocalDate base = LocalDate.of(2026, 12, 1);
        when(checkinStatMapper.selectMonthStats(USER_ID, base.withDayOfMonth(1), base.withDayOfMonth(31)))
                .thenReturn(List.of(
                        stat(base, 3, 0, "0.00", 0),
                        stat(base.plusDays(1), 3, 2, "66.67", 0),
                        stat(base.plusDays(2), 1, 1, "100.00", 1),
                        stat(base.plusDays(3), 2, 0, "0.00", 0)
                ));
        when(checkinStatMapper.selectMaxStreakEver(USER_ID)).thenReturn(12);
        when(timeBlockMapper.selectTotalMinutes(USER_ID)).thenReturn(456);

        CheckinMonthSummaryVO vo = service.checkinSummary(USER_ID, "2026-12");

        assertThat(vo.getMonth()).isEqualTo("2026-12");
        assertThat(vo.getSummary().getCheckinDays()).isEqualTo(2);
        assertThat(vo.getSummary().getLongestStreak()).isEqualTo(12);
        assertThat(vo.getSummary().getTotalMinutes()).isEqualTo(456);
    }

    @Test
    @DisplayName("空月份：days 为空列表，summary 全 0")
    void checkinSummaryEmptyMonth() {
        when(checkinStatMapper.selectMonthStats(USER_ID,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))).thenReturn(List.of());
        when(checkinStatMapper.selectMaxStreakEver(USER_ID)).thenReturn(0);
        when(timeBlockMapper.selectTotalMinutes(USER_ID)).thenReturn(0);

        CheckinMonthSummaryVO vo = service.checkinSummary(USER_ID, "2026-02");

        assertThat(vo.getDays()).isEmpty();
        assertThat(vo.getSummary().getCheckinDays()).isZero();
        assertThat(vo.getSummary().getLongestStreak()).isZero();
        assertThat(vo.getSummary().getTotalMinutes()).isZero();
    }

    @Test
    @DisplayName("月份格式非法（2026/12、2026-13）→ 1009")
    void checkinSummaryRejectsIllegalMonth() {
        assertThatThrownBy(() -> service.checkinSummary(USER_ID, "2026/12"))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));

        assertThatThrownBy(() -> service.checkinSummary(USER_ID, "2026-13"))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
    }

    // ---------- 内部辅助 ----------

    private CheckinStat stat(LocalDate date, int total, int done, String rate, int streak) {
        CheckinStat row = new CheckinStat();
        row.setUserId(USER_ID);
        row.setStatDate(date);
        row.setTotalCount(total);
        row.setDoneCount(done);
        row.setSkippedCount(0);
        row.setCompletionRate(new BigDecimal(rate));
        row.setSuccess(done == total ? 1 : 0);
        row.setStreak(streak);
        return row;
    }

    private DailyTaskSegment segment(Long id, Long taskId, int seq, int estMinutes, String status, LocalDateTime completedAt) {
        DailyTaskSegment seg = new DailyTaskSegment();
        seg.setId(id);
        seg.setTaskId(taskId);
        seg.setSeq(seq);
        seg.setEstMinutes(estMinutes);
        seg.setStatus(status);
        seg.setCompletedAt(completedAt);
        return seg;
    }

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
