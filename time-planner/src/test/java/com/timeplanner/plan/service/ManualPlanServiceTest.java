package com.timeplanner.plan.service;

import com.timeplanner.common.BizException;
import com.timeplanner.entity.CheckinStat;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.mapper.CheckinStatMapper;
import com.timeplanner.mapper.DailyTaskMapper;
import com.timeplanner.plan.dispatch.DispatchService;
import com.timeplanner.plan.dispatch.dto.PlanProgressVO;
import com.timeplanner.plan.dto.CheckinRequest;
import com.timeplanner.plan.dto.ManualPlanCreateRequest;
import com.timeplanner.plan.dto.ManualTreeUpdateRequest;
import com.timeplanner.plan.dto.PlanDetailVO;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ManualPlanProjectionMapper;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.service.ReplanService;
import com.timeplanner.service.CheckinStatService;
import org.apache.ibatis.annotations.Insert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 手动清单计划单测：
 *  - 不预先下发（确认后 daily_task 零新增）
 *  - 打卡才按需投影一条 MANUAL_PLAN / DONE 的 daily_task，并落到补记日期
 *  - 撤销 / 改期 / 重复打卡的投影与重算口径
 *  - MANUAL 的 progress 口径、已完成任务不可删、改名同步投影
 */
@ExtendWith(MockitoExtension.class)
class ManualPlanServiceTest {

    private static final Long USER_ID = 7L;
    private static final Long PLAN_ID = 11L;
    private static final Long PHASE_ID = 31L;
    private static final Long TASK_ID = 21L;

    @Mock
    private StudyPlanMapper studyPlanMapper;
    @Mock
    private PlanPhaseMapper planPhaseMapper;
    @Mock
    private PlanTaskMapper planTaskMapper;
    @Mock
    private PlanTreeIncrementalService treeIncrementalService;
    @Mock
    private ManualPlanProjectionMapper projectionMapper;
    @Mock
    private CheckinStatService checkinStatService;
    @Mock
    private StudyPlanService studyPlanService;

    private ManualPlanService service;

    @BeforeEach
    void setUp() {
        service = new ManualPlanService(studyPlanMapper, planPhaseMapper, planTaskMapper,
                treeIncrementalService, projectionMapper, checkinStatService, studyPlanService);
        lenient().when(studyPlanService.detail(anyLong(), anyLong())).thenReturn(new PlanDetailVO());
        lenient().when(studyPlanMapper.insert(any(StudyPlan.class))).thenAnswer(inv -> {
            ((StudyPlan) inv.getArgument(0)).setId(PLAN_ID);
            return 1;
        });
    }

    // ------------------------------------------------------------------ 1 创建
    @Test
    @DisplayName("1 创建直落 DRAFT，create_mode=MANUAL，不经过 GENERATING")
    void createGoesStraightToDraft() {
        ManualPlanCreateRequest req = new ManualPlanCreateRequest();
        req.setTitle("2027 考研英语一");
        req.setDeadline(LocalDate.now().plusDays(90));

        service.create(USER_ID, req);

        ArgumentCaptor<StudyPlan> captor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).insert(captor.capture());
        StudyPlan saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(StudyPlan.STATUS_DRAFT);
        assertThat(saved.getStatus()).isNotEqualTo(StudyPlan.STATUS_GENERATING);
        assertThat(saved.getCreateMode()).isEqualTo(StudyPlan.CREATE_MODE_MANUAL);
        assertThat(saved.getGenerator()).isEqualTo("MANUAL");
        assertThat(saved.getCurrentVersion()).isEqualTo(1);
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        verify(projectionMapper, never()).upsert(any(), any(), any(), any(), any(), any(), any(), any());
        verify(checkinStatService, never()).recalcRange(anyLong(), any());
    }

    // ------------------------------------------------------------------ 2 确认不预先下发
    @Test
    @DisplayName("2 确认只改状态：不调用 DispatchService，daily_task 零新增")
    void confirmManualDoesNotPreDispatch() {
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_DRAFT));

        service.confirmManual(USER_ID, PLAN_ID);

        ArgumentCaptor<StudyPlan> captor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(studyPlanMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
        verify(projectionMapper, never()).upsert(any(), any(), any(), any(), any(), any(), any(), any());
        verify(checkinStatService, never()).recalcRange(anyLong(), any());
        verify(studyPlanMapper, never()).selectByIdForUpdate(anyLong());
    }

    // ------------------------------------------------------------------ 3 打卡投影
    @Test
    @DisplayName("3 打卡生成一条 source=MANUAL_PLAN、status=DONE、task_date=补记日期的投影")
    void checkinCreatesManualPlanProjectionOnBackdatedDay() throws Exception {
        LocalDate target = LocalDate.now().minusDays(3);
        LocalDateTime at = target.atTime(21, 30);
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(pendingTask());
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID)).thenReturn(null);

        service.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("DONE", at));

        verify(planTaskMapper).updateManualCheckin(TASK_ID, PlanTask.STATUS_DONE, at);
        verify(projectionMapper).upsert(eq(USER_ID), eq(target), eq("高数·极限精讲"), eq(TASK_ID),
                eq(60), eq(1), eq(at), eq(0));
        assertThat(upsertSql()).contains("'MANUAL_PLAN'").contains("'DONE'");
    }

    // ------------------------------------------------------------------ 4 重算 + checkin_stat done+1
    @Test
    @DisplayName("4 打卡后 recalcRange 参数为补记日期，checkin_stat 该日快照 done+1")
    void checkinRecalculatesAndWritesStatSnapshot() {
        // 固定时钟：真实实现校验"补记时间不得晚于当前时间"，且 recalcRange 以"今天"为重算上界。
        // 原先硬编码 today 09:00 + 系统时间，09:00 前跑测试必挂、跨午夜也会挂；注入 Clock 后彻底消除。
        Clock clock = Clock.fixed(LocalDateTime.of(2026, 6, 15, 12, 0)
                .atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        LocalDate today = LocalDate.now(clock);
        LocalDateTime at = today.atTime(9, 0);

        CheckinStatMapper checkinStatMapper = mock(CheckinStatMapper.class);
        DailyTaskMapper dailyTaskMapper = mock(DailyTaskMapper.class);
        CheckinStatService realStat = new CheckinStatService(checkinStatMapper, dailyTaskMapper, clock);
        ManualPlanService realStatService = new ManualPlanService(studyPlanMapper, planPhaseMapper,
                planTaskMapper, treeIncrementalService, projectionMapper, realStat, studyPlanService, clock);

        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(pendingTask());
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID)).thenReturn(null);
        DailyTask projection = new DailyTask();
        projection.setId(88L);
        projection.setTaskDate(today);
        projection.setStatus(DailyTask.STATUS_DONE);
        when(dailyTaskMapper.selectList(any())).thenReturn(List.of(projection));

        realStatService.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("DONE", at));

        ArgumentCaptor<CheckinStat> captor = ArgumentCaptor.forClass(CheckinStat.class);
        verify(checkinStatMapper).insert(captor.capture());
        CheckinStat snapshot = captor.getValue();
        assertThat(snapshot.getStatDate()).isEqualTo(today);
        assertThat(snapshot.getTotalCount()).isEqualTo(1);
        assertThat(snapshot.getDoneCount()).isEqualTo(1);
        assertThat(snapshot.getSuccess()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 5 补记到 3 天前
    @Test
    @DisplayName("5 补记到 3 天前：那天有快照、今天不新增")
    void backdatedCheckinWritesOnlyThatDaySnapshot() {
        LocalDate target = LocalDate.now().minusDays(3);
        LocalDateTime at = target.atTime(20, 0);

        CheckinStatMapper checkinStatMapper = mock(CheckinStatMapper.class);
        DailyTaskMapper dailyTaskMapper = mock(DailyTaskMapper.class);
        CheckinStatService realStat = new CheckinStatService(checkinStatMapper, dailyTaskMapper);
        ManualPlanService realStatService = new ManualPlanService(studyPlanMapper, planPhaseMapper,
                planTaskMapper, treeIncrementalService, projectionMapper, realStat, studyPlanService);

        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(pendingTask());
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID)).thenReturn(null);

        // 重算从补记日开始向后滚动：只有补记那一天存在已完成投影
        when(dailyTaskMapper.selectList(any()))
                .thenReturn(List.of(projection(target)))
                .thenReturn(List.of());

        realStatService.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("DONE", at));

        ArgumentCaptor<CheckinStat> captor = ArgumentCaptor.forClass(CheckinStat.class);
        verify(checkinStatMapper, times(1)).insert(captor.capture());
        assertThat(captor.getValue().getStatDate()).isEqualTo(target);
        assertThat(captor.getValue().getDoneCount()).isEqualTo(1);
        // 今天没有任务 → 快照被删除而不是新增（补记日之后共 3 天：+1、+2、今天）
        verify(checkinStatMapper, times(3)).delete(any());
    }

    // ------------------------------------------------------------------ 6 撤销
    @Test
    @DisplayName("6 撤销：投影逻辑删、plan_task 回 PENDING、completed_at 清空、原日期重算")
    void revokeDeletesProjectionAndRestoresTask() {
        LocalDate oldDate = LocalDate.now().minusDays(2);
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        PlanTask done = pendingTask();
        done.setStatus(PlanTask.STATUS_DONE);
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(done);
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID)).thenReturn(projection(oldDate));

        service.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("PENDING", null));

        verify(planTaskMapper).updateManualCheckin(TASK_ID, PlanTask.STATUS_PENDING, null);
        verify(projectionMapper).logicalDeleteByPlanTaskId(TASK_ID);
        verify(checkinStatService).recalcRange(USER_ID, oldDate);
        verify(projectionMapper, never()).upsert(any(), any(), any(), any(), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------ 7 改补记日期
    @Test
    @DisplayName("7 改补记日期（旧→新）：旧投影删、新投影建、从较早日期重算")
    void movingCheckinDateDeletesOldAndUpsertsNew() {
        LocalDate oldDate = LocalDate.now().minusDays(1);
        LocalDate newDate = LocalDate.now().minusDays(5);
        LocalDateTime at = newDate.atTime(8, 15);
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        PlanTask done = pendingTask();
        done.setStatus(PlanTask.STATUS_DONE);
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(done);
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID)).thenReturn(projection(oldDate));

        service.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("DONE", at));

        verify(projectionMapper).logicalDeleteByPlanTaskId(TASK_ID);
        verify(projectionMapper).upsert(eq(USER_ID), eq(newDate), eq("高数·极限精讲"), eq(TASK_ID),
                eq(60), eq(1), eq(at), eq(0));
        verify(checkinStatService).recalcRange(USER_ID, newDate);
        verify(checkinStatService, never()).recalcRange(eq(USER_ID), eq(oldDate));
    }

    // ------------------------------------------------------------------ 8 撤销后同日重新打卡
    @Test
    @DisplayName("8 撤销后同日重新打卡：走 ON DUPLICATE KEY 复活，不产生第二行")
    void recheckinSameDayUsesUpsertRevival() throws Exception {
        LocalDateTime at = LocalDateTime.now().minusMinutes(1);
        LocalDate today = at.toLocalDate();
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(pendingTask());
        when(projectionMapper.selectActiveByPlanTaskId(TASK_ID))
                .thenReturn(projection(today))
                .thenReturn(null);

        service.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("PENDING", null));
        service.checkin(USER_ID, PLAN_ID, TASK_ID, checkinRequest("DONE", at));

        // 只有 upsert 一条写入路径（唯一键复活语义见 Mapper 注释）
        assertThat(upsertSql()).contains("ON DUPLICATE KEY UPDATE");
        // 同日重新打卡不删旧投影（旧投影已被撤销删除），只 upsert 一次
        verify(projectionMapper, times(1)).logicalDeleteByPlanTaskId(TASK_ID);
        verify(projectionMapper, times(1)).upsert(eq(USER_ID), eq(today), eq("高数·极限精讲"), eq(TASK_ID),
                eq(60), eq(1), eq(at), eq(0));
    }

    // ------------------------------------------------------------------ 9a progress 口径
    @Test
    @DisplayName("9 MANUAL 计划 progress：done/total 口径，且不走 DispatchService")
    void manualProgressUsesDoneOverTotal() {
        StudyPlanMapper spm = mock(StudyPlanMapper.class);
        PlanTaskMapper ptm = mock(PlanTaskMapper.class);
        DispatchService dispatchService = mock(DispatchService.class);
        StudyPlanService sps = new StudyPlanService(spm, ptm, mock(CategoryMapper.class),
                mock(PlanGenerateService.class), mock(PlanTreeService.class), dispatchService,
                mock(ReplanService.class), "rule");
        when(spm.selectById(PLAN_ID)).thenReturn(manualPlan(StudyPlan.STATUS_CONFIRMED));
        when(ptm.selectList(any())).thenReturn(List.of(
                taskWithStatus("A", PlanTask.STATUS_DONE),
                taskWithStatus("B", PlanTask.STATUS_DONE),
                taskWithStatus("C", PlanTask.STATUS_PENDING)));

        PlanProgressVO vo = sps.progress(USER_ID, PLAN_ID);

        assertThat(vo.totalTasks()).isEqualTo(3);
        assertThat(vo.doneCount()).isEqualTo(2);
        assertThat(vo.dispensedCount()).isEqualTo(3);
        assertThat(vo.pendingCount()).isEqualTo(1);
        assertThat(vo.completionRate()).isEqualByComparingTo(new BigDecimal("66.67"));
        assertThat(vo.nextTaskTitle()).isEqualTo("C");
        verify(dispatchService, never()).progress(any(StudyPlan.class));
    }

    // ------------------------------------------------------------------ 9b 已完成后不可删
    @Test
    @DisplayName("9 DONE 任务不可删：抛 BizException(1013)")
    void doneTaskCannotBeRemoved() {
        PlanTreeIncrementalService incremental = new PlanTreeIncrementalService(
                planPhaseMapper, planTaskMapper, projectionMapper);
        PlanTask done = pendingTask();
        done.setStatus(PlanTask.STATUS_DONE);
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(done);

        ManualTreeUpdateRequest req = new ManualTreeUpdateRequest();
        req.setRemoveTaskIds(List.of(TASK_ID));

        assertThatThrownBy(() -> incremental.apply(manualPlan(StudyPlan.STATUS_DRAFT), req))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getCode()).isEqualTo(1013))
                .hasMessageContaining("已完成任务不可删除");
        verify(planTaskMapper, never()).deleteBatchIds(any());
    }

    // ------------------------------------------------------------------ 9c 改名同步投影
    @Test
    @DisplayName("9 已打卡任务改名/改时长后同步投影 title/est_minutes，且不覆盖 status")
    void renamingDoneTaskSyncsProjection() {
        PlanTreeIncrementalService incremental = new PlanTreeIncrementalService(
                planPhaseMapper, planTaskMapper, projectionMapper);
        PlanTask done = pendingTask();
        done.setStatus(PlanTask.STATUS_DONE);
        done.setTitle("旧标题");
        when(planTaskMapper.selectById(TASK_ID)).thenReturn(done);
        PlanPhase phase = new PlanPhase();
        phase.setId(PHASE_ID);
        phase.setPlanId(PLAN_ID);
        phase.setVersion(1);
        when(planPhaseMapper.selectById(PHASE_ID)).thenReturn(phase);

        ManualTreeUpdateRequest.Task t = new ManualTreeUpdateRequest.Task();
        t.setId(TASK_ID);
        t.setTitle("新标题");
        t.setEstMinutes(90);
        ManualTreeUpdateRequest.Phase p = new ManualTreeUpdateRequest.Phase();
        p.setId(PHASE_ID);
        p.setName("基础巩固期");
        p.setTasks(List.of(t));
        ManualTreeUpdateRequest req = new ManualTreeUpdateRequest();
        req.setPhases(List.of(p));

        incremental.apply(manualPlan(StudyPlan.STATUS_CONFIRMED), req);

        verify(projectionMapper).syncProjection(TASK_ID, "新标题", 90);
        ArgumentCaptor<PlanTask> captor = ArgumentCaptor.forClass(PlanTask.class);
        verify(planTaskMapper).updateById(captor.capture());
        PlanTask updated = captor.getValue();
        assertThat(updated.getStatus()).isNull();
        assertThat(updated.getDispensedDate()).isNull();
        assertThat(updated.getCompletedAt()).isNull();
        assertThat(updated.getTitle()).isEqualTo("新标题");
    }

    // ------------------------------------------------------------------ fixtures
    /** 读取 upsert 的注解 SQL：直接断言 source/status 与唯一键复活语义 */
    private String upsertSql() throws Exception {
        Method upsert = ManualPlanProjectionMapper.class.getMethod("upsert", Long.class, LocalDate.class,
                String.class, Long.class, Integer.class, Integer.class, LocalDateTime.class, Integer.class);
        Insert annotation = upsert.getAnnotation(Insert.class);
        assertThat(annotation).isNotNull();
        return annotation.value()[0];
    }

    private StudyPlan manualPlan(String status) {
        StudyPlan plan = new StudyPlan();
        plan.setId(PLAN_ID);
        plan.setUserId(USER_ID);
        plan.setStatus(status);
        plan.setCreateMode(StudyPlan.CREATE_MODE_MANUAL);
        plan.setCurrentVersion(1);
        return plan;
    }

    private PlanTask pendingTask() {
        PlanTask task = new PlanTask();
        task.setId(TASK_ID);
        task.setPlanId(PLAN_ID);
        task.setPhaseId(PHASE_ID);
        task.setVersion(1);
        task.setTitle("高数·极限精讲");
        task.setEstMinutes(60);
        task.setPriority(1);
        task.setStatus(PlanTask.STATUS_PENDING);
        return task;
    }

    private PlanTask taskWithStatus(String title, String status) {
        PlanTask task = new PlanTask();
        task.setTitle(title);
        task.setStatus(status);
        return task;
    }

    private DailyTask projection(LocalDate date) {
        DailyTask task = new DailyTask();
        task.setId(88L);
        task.setPlanTaskId(TASK_ID);
        task.setTaskDate(date);
        task.setStatus(DailyTask.STATUS_DONE);
        return task;
    }

    private CheckinRequest checkinRequest(String status, LocalDateTime completedAt) {
        CheckinRequest req = new CheckinRequest();
        req.setStatus(status);
        req.setCompletedAt(completedAt);
        return req;
    }
}
