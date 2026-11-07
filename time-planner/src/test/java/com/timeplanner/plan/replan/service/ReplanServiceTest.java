package com.timeplanner.plan.replan.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.plan.dispatch.CapacityProvider;
import com.timeplanner.plan.dispatch.GreedyDispatcher;
import com.timeplanner.plan.entity.PlanPhase;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.PlanPhaseMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.dispatch.DailyTaskUpsertMapper;
import com.timeplanner.plan.replan.ReplanApiException;
import com.timeplanner.plan.replan.dto.ReplanConfirmRequest;
import com.timeplanner.plan.replan.dto.ReplanPreviewVO;
import com.timeplanner.plan.replan.dto.ReplanResultVO;
import com.timeplanner.plan.replan.dto.ReplanStatsVO;
import com.timeplanner.plan.replan.dto.ReplanVersionVO;
import com.timeplanner.plan.replan.entity.ReplanLog;
import com.timeplanner.plan.replan.mapper.ReplanLogMapper;
import com.timeplanner.plan.replan.mapper.ReplanStatsMapper;
import com.timeplanner.plan.replan.mapper.ReplanStatsMapper.DateMinutesRow;
import com.timeplanner.plan.service.PlanTreeService;
import com.timeplanner.plan.service.PlanTreeService.PhaseWithTasks;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ReplanService 单元测试（模块 E R2：只读预览，离线无数据库）
 *
 * 覆盖：状态门禁（PAUSED/截止日）、候选集口径（DONE/SKIPPED/当天/CUT/ARCHIVED）、
 * 禁独占排程、P3→P2 裁剪编排、14 天统计口径、diff、snapshot hash 稳定性、
 * 只读性（无任何业务写）与版本时间线派生。
 * 口径依据：《模块E-滚动重排-R1口径与文件清单.md》D1~D9。
 */
@ExtendWith(MockitoExtension.class)
class ReplanServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long PLAN_ID = 1L;

    private final LocalDate today = LocalDate.now();

    @Mock
    private PlanTreeService treeService;

    @Mock
    private PlanTaskMapper planTaskMapper;

    @Mock
    private PlanPhaseMapper planPhaseMapper;

    @Mock
    private StudyPlanMapper studyPlanMapper;

    @Mock
    private DailyTaskUpsertMapper dailyTaskUpsertMapper;

    @Mock
    private CapacityProvider capacityProvider;

    @Mock
    private ReplanStatsMapper statsMapper;

    @Mock
    private ReplanLogMapper replanLogMapper;

    private ReplanService service;

    @BeforeEach
    void setUp() {
        service = new ReplanService(treeService, planTaskMapper, planPhaseMapper,
                studyPlanMapper, dailyTaskUpsertMapper,
                new GreedyDispatcher(3, 300), List.of(capacityProvider),
                statsMapper, replanLogMapper, 0.8);
    }

    // ===================== 状态门禁 =====================

    @Test
    @DisplayName("R1 PAUSED 计划拒绝重排：1009 + 提示先恢复")
    void pausedPlanIsRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_PAUSED, today.plusDays(10));

        assertThatThrownBy(() -> service.preview(plan))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("恢复")
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1009));
    }

    @Test
    @DisplayName("R2 截止日不晚于今天拒绝重排：1012")
    void deadlineNotAfterTodayIsRejected() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today);

        assertThatThrownBy(() -> service.preview(plan))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1012));

        StudyPlan past = plan(StudyPlan.STATUS_CONFIRMED, today.minusDays(1));
        assertThatThrownBy(() -> service.preview(past))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1012));
    }

    // ===================== 候选集口径（D3） =====================

    @Test
    @DisplayName("R3 候选集：DONE保留、SKIPPED不复活、当天DISPENSED固定、CUT/ARCHIVED排除、逾期/未来/DELAYED/PENDING入候选")
    void candidateSetFollowsLockedRules() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_DONE, 60, 2, null),                    // DONE → doneKept
                task(2L, PlanTask.STATUS_PENDING, 60, 1, null),                  // PENDING → 候选（P1）
                task(3L, PlanTask.STATUS_DELAYED, 60, 1, today.minusDays(5)),    // DELAYED → 候选（P1）
                task(4L, PlanTask.STATUS_DISPENSED, 60, 1, today),               // 当天 → 固定不动
                task(5L, PlanTask.STATUS_DISPENSED, 60, 1, today.minusDays(2)),  // 过去逾期 → 候选（P1）
                task(6L, PlanTask.STATUS_DISPENSED, 60, 1, today.plusDays(3)),   // 未来未完成 → 候选（P1）
                task(7L, PlanTask.STATUS_CUT, 60, 3, null),                      // CUT → 排除
                task(8L, PlanTask.STATUS_ARCHIVED, 60, 2, null),                 // ARCHIVED → 排除
                task(9L, PlanTask.STATUS_PENDING, 60, 1, null));                 // PENDING 但被 SKIPPED → 排除
        stubPreview(plan, tasks, List.of(9L), List.of(), 300);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.candidateCount()).isEqualTo(4); // 2,3,5,6
        assertThat(vo.placements()).hasSize(4);
        assertThat(vo.placements()).allSatisfy(p -> {
            assertThat(p.taskId()).isIn(2L, 3L, 5L, 6L);
            assertThat(p.date()).isEqualTo(today.plusDays(1)); // 容量充足，全部排明天
            assertThat(p.status()).isEqualTo(PlanTask.STATUS_DISPENSED);
        });
        assertThat(vo.delayed()).isEmpty();
        // 候选全为 P1：无任何可裁项
        assertThat(vo.cuttable()).isEmpty();
        assertThat(vo.diff().doneKept()).isEqualTo(1);
        assertThat(vo.diff().skipped()).isEqualTo(1);
        // diff：PENDING无旧日期→moved；DELAYED与逾期→rejoined；未来日期≠新日期→moved
        assertThat(vo.diff().moved()).isEqualTo(2);
        assertThat(vo.diff().rejoined()).isEqualTo(2);
        assertThat(vo.diff().keptDate()).isZero();
        assertThat(vo.overCapacityDays()).isEmpty();
    }

    @Test
    @DisplayName("R4 候选为空（全 DONE/当天）：返回空预览 + 提示文案，hash 仍为合法 64 位十六进制")
    void emptyCandidatesReturnsEmptyPreview() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(1)),
                task(2L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(2)));
        stubPreview(plan, tasks, List.of(), List.of(), null);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.candidateCount()).isZero();
        assertThat(vo.placements()).isEmpty();
        assertThat(vo.delayed()).isEmpty();
        assertThat(vo.cuttable()).isEmpty();
        assertThat(vo.diff().doneKept()).isEqualTo(2);
        assertThat(vo.warning()).contains("无可重排任务");
        assertThat(vo.snapshotHash()).matches("[0-9a-f]{64}");
        assertThat(vo.stats().dueCount()).isEqualTo(2);
        assertThat(vo.stats().doneCount()).isEqualTo(2);
        assertThat(vo.stats().completionRate()).isEqualByComparingTo(BigDecimal.valueOf(100));
    }

    // ===================== 禁独占排程（D1） =====================

    @Test
    @DisplayName("R5 禁独占：cap=25 低于单任务 30min 时不再空日独占，P1 直接进 DELAYED 并显著提示")
    void noSoloDuringReplan() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(task(1L, PlanTask.STATUS_PENDING, 30, 1, null));
        stubPreview(plan, tasks, List.of(), List.of(), 25);

        ReplanPreviewVO vo = service.preview(plan);

        // allowSolo=true 时该任务会被第 3 层独占排入（见 GreedyDispatcherTest T7）；重排必须不独占
        assertThat(vo.placements()).isEmpty();
        assertThat(vo.delayed()).hasSize(1);
        assertThat(vo.delayed().get(0).priority()).isEqualTo(PlanTask.PRIORITY_CORE);
        assertThat(vo.diff().delayed()).isEqualTo(1);
        assertThat(vo.cuttable()).isEmpty(); // P1 不可裁
        assertThat(vo.warning()).contains("优先级1").contains("延长截止日期");
    }

    // ===================== 裁剪编排（D2） =====================

    @Test
    @DisplayName("R6 裁剪编排：单日容量不足时先裁 P3 再裁 P2，P1 保留排入，cuttable 只含 P2/P3")
    void cutOrchestrationP3ThenP2() {
        // from=明天，deadline=明天：只有 1 个排期日，cap=100 → 最多装 1 条 60min 任务
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(1));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(3L, PlanTask.STATUS_PENDING, 60, 3, null));
        stubPreview(plan, tasks, List.of(), List.of(), 100);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.placements()).hasSize(1);
        assertThat(vo.placements().get(0).taskId()).isEqualTo(1L); // P1 保留
        assertThat(vo.delayed()).isEmpty(); // P2/P3 裁掉后不再 DELAYED
        assertThat(vo.cuttable()).hasSize(2);
        assertThat(vo.cuttable()).allSatisfy(c ->
                assertThat(c.taskId()).isIn(2L, 3L)); // P2/P3，绝不含 P1
        assertThat(vo.diff().cut()).isEqualTo(2);
        assertThat(vo.diff().delayed()).isZero();
        assertThat(vo.warning()).contains("裁剪");
        // 裁剪是建议：预览不落任何库（只读断言见 R9）
    }

    @Test
    @DisplayName("R7 容量充足时零裁剪零延期，cuttable 仅作可勾选建议")
    void noCutWhenCapacitySufficient() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(3L, PlanTask.STATUS_PENDING, 60, 3, null));
        stubPreview(plan, tasks, List.of(), List.of(), 300);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.cuttable()).isNotEmpty(); // 含 P2/P3 候选即列出（用户可勾选，见 R7b）
        assertThat(vo.diff().cut()).isZero();   // 容量充足，无实际裁剪
        assertThat(vo.delayed()).isEmpty();
        assertThat(vo.placements()).hasSize(3);
        assertThat(vo.warning()).isNull();
    }

    @Test
    @DisplayName("R7b cuttable 覆盖全部 P2/P3 候选（供用户勾选），P1 绝不出现")
    void cuttableCoversAllP2P3Candidates() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(3L, PlanTask.STATUS_PENDING, 60, 3, null));
        stubPreview(plan, tasks, List.of(), List.of(), 300);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.cuttable()).hasSize(2);
        assertThat(vo.cuttable()).allSatisfy(c ->
                assertThat(c.taskId()).isIn(2L, 3L));
        assertThat(vo.diff().cut()).isZero(); // 容量充足，无实际裁剪
    }

    // ===================== 14 天统计口径（方案 §4） =====================

    @Test
    @DisplayName("R8 统计口径：窗口内到期/逾期/DELAYED 计数、CUT 与窗外排除、完成率、实际日均与记录天数")
    void statsFollowSpec() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> statsTasks = List.of(
                task(1L, PlanTask.STATUS_DONE, 60, 2, today),                    // 窗内完成
                task(2L, PlanTask.STATUS_PENDING, 60, 2, today.minusDays(3)),    // 窗内逾期未完成
                task(3L, PlanTask.STATUS_DELAYED, 60, 2, null),                  // DELAYED（无日期也计入）
                task(4L, PlanTask.STATUS_CUT, 60, 3, today.minusDays(1)),        // CUT 排除
                task(5L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(20)),      // 窗外 DONE 排除
                task(6L, PlanTask.STATUS_DISPENSED, 60, 2, today.plusDays(2)));  // 未来未到期排除
        // 候选树只需 1 条可排任务，统计走 planTaskMapper.selectList
        PlanTask treeTask = task(10L, PlanTask.STATUS_PENDING, 60, 2, null);
        when(planTaskMapper.selectList(any())).thenReturn(statsTasks);
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(List.of(phase(1, treeTask)));
        when(statsMapper.selectSkippedPlanTaskIds(PLAN_ID, 1)).thenReturn(List.of());
        when(statsMapper.selectStudyMinutesByDate(eq(USER_ID), any(LocalDate.class), eq(today)))
                .thenReturn(List.of(minutesRow(today.minusDays(1), 60), minutesRow(today.minusDays(3), 90)));
        when(capacityProvider.capOf(eq(USER_ID), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);

        ReplanPreviewVO vo = service.preview(plan);

        ReplanStatsVO stats = vo.stats();
        assertThat(stats.windowStart()).isEqualTo(today.minusDays(13));
        assertThat(stats.windowEnd()).isEqualTo(today);
        assertThat(stats.sampleDays()).isEqualTo(14);
        assertThat(stats.recordDays()).isEqualTo(2);
        assertThat(stats.dueCount()).isEqualTo(3);   // 1,2,3
        assertThat(stats.doneCount()).isEqualTo(1);
        assertThat(stats.completionRate()).isEqualByComparingTo(new BigDecimal("33.33"));
        assertThat(stats.delayedCount()).isEqualTo(2); // 2（逾期）+ 3（DELAYED），去重
        assertThat(stats.actualDailyMinutes()).isEqualTo(75); // (60+90)/2 记录天数
        assertThat(vo.placements()).hasSize(1); // 树中唯一候选正常排入
    }

    @Test
    @DisplayName("R8b 无到期任务且无时间记录：completionRate 为 null、日均 0，不误判为 0%")
    void statsNoDueNoRecords() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(task(1L, PlanTask.STATUS_PENDING, 60, 2, null));
        stubPreview(plan, tasks, List.of(), List.of(), 300);

        ReplanPreviewVO vo = service.preview(plan);

        assertThat(vo.stats().dueCount()).isZero();
        assertThat(vo.stats().completionRate()).isNull();
        assertThat(vo.stats().recordDays()).isZero();
        assertThat(vo.stats().actualDailyMinutes()).isZero();
    }

    // ===================== snapshot hash（D8） =====================

    @Test
    @DisplayName("R9 hash 稳定性：同输入同 hash（64 位十六进制），候选集变化则 hash 变化")
    void snapshotHashIsDeterministicAndSensitive() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> treeA = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null));
        List<PlanTask> treeB = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(3L, PlanTask.STATUS_PENDING, 60, 3, null));
        when(planTaskMapper.selectList(any())).thenReturn(List.of());
        when(treeService.loadTree(PLAN_ID, 1)).thenReturn(
                List.of(phase(1, treeA.get(0), treeA.get(1))),
                List.of(phase(1, treeA.get(0), treeA.get(1))),
                List.of(phase(1, treeB.get(0), treeB.get(1), treeB.get(2))));
        when(statsMapper.selectSkippedPlanTaskIds(PLAN_ID, 1)).thenReturn(List.of());
        when(statsMapper.selectStudyMinutesByDate(eq(USER_ID), any(LocalDate.class), eq(today))).thenReturn(List.of());
        when(capacityProvider.capOf(eq(USER_ID), any(StudyPlan.class), any(LocalDate.class))).thenReturn(300);

        String hashA1 = service.preview(plan).snapshotHash();
        String hashA2 = service.preview(plan).snapshotHash();
        String hashB = service.preview(plan).snapshotHash();

        assertThat(hashA1).matches("[0-9a-f]{64}");
        assertThat(hashA2).isEqualTo(hashA1); // 同快照确定性：confirm 重算可比对
        assertThat(hashB).isNotEqualTo(hashA1); // 候选集变化 → 409 依据
    }

    // ===================== 只读性（R2 核心边界） =====================

    @Test
    @DisplayName("R10 预览只读不落库：无任何 plan_task / replan_log / replaceTree 写操作")
    void previewWritesNothing() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tasks = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(1)));
        stubPreview(plan, tasks, List.of(), List.of(), 300);

        service.preview(plan);

        verify(planTaskMapper, never()).insert(any(PlanTask.class));
        verify(planTaskMapper, never()).updateById(any(PlanTask.class));
        verify(planTaskMapper, never()).update(any(PlanTask.class), any(Wrapper.class));
        verify(planTaskMapper, never()).deleteById(anyLong());
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
        verify(replanLogMapper, never()).updateById(any(ReplanLog.class));
        verify(treeService, times(1)).loadTree(PLAN_ID, 1);
        verify(treeService, never()).replaceTree(anyLong(), anyInt(), any(PlanSuggestion.class));
        verify(replanLogMapper, never()).selectTimelineByPlanId(anyLong());
    }

    // ===================== 版本时间线 =====================

    @Test
    @DisplayName("R11 versions：按 version 派生，v1 无 replanLog，v2 关联留档并标记 isCurrent")
    void versionsDeriveFromPlanTaskAndLog() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        plan.setCurrentVersion(2);
        LocalDateTime t1 = LocalDateTime.of(2026, 11, 1, 10, 0);
        LocalDateTime t2 = LocalDateTime.of(2026, 11, 5, 10, 0);
        List<PlanTask> all = List.of(
                taskOfVersion(1L, 1, PlanTask.STATUS_PENDING, t1),
                taskOfVersion(2L, 1, PlanTask.STATUS_DONE, t1),
                taskOfVersion(3L, 1, PlanTask.STATUS_DONE, t1),
                taskOfVersion(4L, 2, PlanTask.STATUS_PENDING, t2),
                taskOfVersion(5L, 2, PlanTask.STATUS_DONE, t2));
        when(planTaskMapper.selectList(any())).thenReturn(all);
        ReplanLog log = new ReplanLog();
        log.setPlanId(PLAN_ID);
        log.setFromVersion(1);
        log.setToVersion(2);
        log.setWindowDays(14);
        log.setCompletionRate(new BigDecimal("66.67"));
        log.setDelayedCount(1);
        log.setActualDailyMinutes(75);
        log.setCreatedAt(t2);
        when(replanLogMapper.selectTimelineByPlanId(PLAN_ID)).thenReturn(List.of(log));

        List<ReplanVersionVO> versions = service.versions(plan);

        assertThat(versions).hasSize(2);
        ReplanVersionVO v1 = versions.get(0);
        assertThat(v1.version()).isEqualTo(1);
        assertThat(v1.taskCount()).isEqualTo(3);
        assertThat(v1.doneCount()).isEqualTo(2);
        assertThat(v1.isCurrent()).isFalse();
        assertThat(v1.replanLog()).isNull();
        ReplanVersionVO v2 = versions.get(1);
        assertThat(v2.version()).isEqualTo(2);
        assertThat(v2.taskCount()).isEqualTo(2);
        assertThat(v2.doneCount()).isEqualTo(1);
        assertThat(v2.isCurrent()).isTrue();
        assertThat(v2.createdAt()).isEqualTo(t2);
        assertThat(v2.replanLog()).isNotNull();
        assertThat(v2.replanLog().fromVersion()).isEqualTo(1);
        assertThat(v2.replanLog().toVersion()).isEqualTo(2);
        assertThat(v2.replanLog().completionRate()).isEqualByComparingTo(new BigDecimal("66.67"));
    }

    // ===================== R3：原子确认与幂等（A 必做） =====================

    @Test
    @DisplayName("C1 confirm 成功：归档旧版→复制未裁任务→替换未来投影→推进版本→留档")
    void confirmAppliesReplanAtomically() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null),
                task(3L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(1)));
        stubConfirmReadPath(plan, tree, 300);
        stubConfirmWrites();
        when(studyPlanMapper.advanceVersion(PLAN_ID, 1, 2)).thenReturn(1);

        String hash = service.preview(plan).snapshotHash();
        ReplanResultVO result = service.confirm(USER_ID, PLAN_ID, req("req-ok", 1, hash, List.of()));

        assertThat(result.isNew()).isTrue();
        assertThat(result.fromVersion()).isEqualTo(1);
        assertThat(result.newVersion()).isEqualTo(2);
        assertThat(result.doneKeptCount()).isEqualTo(1);
        assertThat(result.dispensedCount()).isEqualTo(2);
        assertThat(result.cutCount()).isZero();
        assertThat(result.delayedCount()).isZero();
        verify(planTaskMapper).archiveVersion(PLAN_ID, 1);
        verify(studyPlanMapper).advanceVersion(PLAN_ID, 1, 2);
        verify(replanLogMapper).insert(any(ReplanLog.class));
        // 仅 DISPENSED 复制任务投影到每日清单；DONE 保留不投影
        verify(dailyTaskUpsertMapper, times(2)).upsertPlanTask(any());
        verify(dailyTaskUpsertMapper).logicalDeleteFutureTodoProjections(PLAN_ID, 1, today);
    }

    @Test
    @DisplayName("C2 同一 requestId 且 payload 一致：返回首次冻结结果，不重复写入")
    void confirmIsIdempotentForSameRequest() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        String hash = "a".repeat(64);
        ReplanLog previous = log(1, 2, hash, "req-same", 1, 5, 2);
        previous.setCutTaskIds(List.of(11L, 12L));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(replanLogMapper.selectByPlanIdRequestId(PLAN_ID, "req-same")).thenReturn(previous);

        ReplanResultVO result = service.confirm(USER_ID, PLAN_ID, req("req-same", 1, hash, List.of(11L)));

        assertThat(result.isNew()).isFalse();
        assertThat(result.newVersion()).isEqualTo(2);
        assertThat(result.doneKeptCount()).isEqualTo(1);
        assertThat(result.dispensedCount()).isEqualTo(5);
        assertThat(result.cutCount()).isEqualTo(2);
        assertThat(result.delayedCount()).isEqualTo(2);
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
        verify(studyPlanMapper, never()).advanceVersion(anyLong(), anyInt(), anyInt());
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
    }

    @Test
    @DisplayName("C3 同一 requestId 但 payload 被篡改：409，不命中幂等返回")
    void confirmRejectsReusedRequestIdWithDifferentPayload() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(replanLogMapper.selectByPlanIdRequestId(PLAN_ID, "req-reuse"))
                .thenReturn(log(1, 2, "a".repeat(64), "req-reuse", 1, 5, 2));

        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID,
                req("req-reuse", 1, "b".repeat(64), List.of())))
                .isInstanceOf(ReplanApiException.class)
                .hasMessageContaining("requestId")
                .satisfies(e -> assertThat(((ReplanApiException) e).getStatus()).isEqualTo(409));
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
    }

    @Test
    @DisplayName("C3b 同一 requestId 但额外裁剪被篡改：409，不命中幂等返回")
    void confirmRejectsReusedRequestIdWithTamperedCuts() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        String hash = "a".repeat(64);
        ReplanLog previous = log(1, 2, hash, "req-cut", 0, 5, 2);
        previous.setCutTaskIds(List.of(11L, 12L));
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(replanLogMapper.selectByPlanIdRequestId(PLAN_ID, "req-cut")).thenReturn(previous);

        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID,
                req("req-cut", 1, hash, List.of(11L, 99L))))
                .isInstanceOf(ReplanApiException.class)
                .hasMessageContaining("requestId")
                .satisfies(e -> assertThat(((ReplanApiException) e).getStatus()).isEqualTo(409));
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
    }

    @Test
    @DisplayName("C4 snapshotHash 过期：409，零写入")
    void confirmRejectsStaleSnapshotHash() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(task(1L, PlanTask.STATUS_PENDING, 60, 1, null));
        stubConfirmReadPath(plan, tree, 300);

        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID,
                req("req-stale", 1, "c".repeat(64), List.of())))
                .isInstanceOf(ReplanApiException.class)
                .hasMessageContaining("已变化")
                .satisfies(e -> assertThat(((ReplanApiException) e).getStatus()).isEqualTo(409));
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
    }

    @Test
    @DisplayName("C5 版本推进 CAS 失败：409，不留档")
    void confirmRejectsConcurrentVersionAdvance() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(task(1L, PlanTask.STATUS_PENDING, 60, 1, null));
        stubConfirmReadPath(plan, tree, 300);
        stubConfirmWrites();
        when(studyPlanMapper.advanceVersion(PLAN_ID, 1, 2)).thenReturn(0);

        String hash = service.preview(plan).snapshotHash();
        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID, req("req-cas", 1, hash, List.of())))
                .isInstanceOf(ReplanApiException.class)
                .hasMessageContaining("版本已变化")
                .satisfies(e -> assertThat(((ReplanApiException) e).getStatus()).isEqualTo(409));
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
    }

    @Test
    @DisplayName("C6 候选为空：1015，不允许生成空版本")
    void confirmRejectsEmptyCandidates() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(
                task(1L, PlanTask.STATUS_DONE, 60, 2, today.minusDays(1)));
        stubConfirmReadPath(plan, tree, null);

        String hash = service.preview(plan).snapshotHash();
        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID, req("req-empty", 1, hash, List.of())))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("没有可重排任务")
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1015));
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
    }

    @Test
    @DisplayName("C7 裁剪列表含 P1/非候选/重复 ID：1014，零写入")
    void confirmRejectsInvalidCutIds() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(
                task(1L, PlanTask.STATUS_PENDING, 60, 1, null),
                task(2L, PlanTask.STATUS_PENDING, 60, 2, null));
        stubConfirmReadPath(plan, tree, 300);
        String hash = service.preview(plan).snapshotHash();

        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID, req("req-badcut", 1, hash, List.of(1L))))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("不可裁剪")
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1014));
        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID, req("req-dup", 1, hash, List.of(2L, 2L))))
                .hasMessageContaining("重复");
        verify(planTaskMapper, never()).archiveVersion(anyLong(), anyInt());
    }

    @Test
    @DisplayName("C8 跨用户 planId：1006，不暴露其他用户计划")
    void confirmRejectsForeignPlan() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        plan.setUserId(2L);
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);

        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID,
                req("req-foreign", 1, "d".repeat(64), List.of())))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));
        verify(replanLogMapper, never()).selectByPlanIdRequestId(anyLong(), anyString());
    }

    @Test
    @DisplayName("C9 DAO 写入失败：异常向外传播，不推进版本不留档（事务回滚由 Spring 运行时保证）")
    void confirmPropagatesDaoFailure() {
        StudyPlan plan = plan(StudyPlan.STATUS_CONFIRMED, today.plusDays(10));
        List<PlanTask> tree = List.of(task(1L, PlanTask.STATUS_PENDING, 60, 1, null));
        stubConfirmReadPath(plan, tree, 300);
        when(planPhaseMapper.selectVersion(PLAN_ID, 1)).thenReturn(List.of(phaseEntity(1)));
        doThrow(new RuntimeException("boom")).when(planTaskMapper).insertReplanTask(any(PlanTask.class));

        String hash = service.preview(plan).snapshotHash();
        assertThatThrownBy(() -> service.confirm(USER_ID, PLAN_ID, req("req-dao", 1, hash, List.of())))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("boom");
        verify(studyPlanMapper, never()).advanceVersion(anyLong(), anyInt(), anyInt());
        verify(replanLogMapper, never()).insert(any(ReplanLog.class));
    }

    // ===================== 辅助 =====================

    /** confirm 读取路径：锁计划、幂等查询、锁投影 + preview 的全部只读依赖 */
    private void stubConfirmReadPath(StudyPlan plan, List<PlanTask> treeTasks, Integer cap) {
        stubPreview(plan, treeTasks, List.of(), List.of(), cap);
        when(studyPlanMapper.selectByIdForUpdate(PLAN_ID)).thenReturn(plan);
        when(replanLogMapper.selectByPlanIdRequestId(eq(PLAN_ID), anyString())).thenReturn(null);
        when(dailyTaskUpsertMapper.selectActiveProjectionIds(eq(PLAN_ID), eq(plan.getCurrentVersion())))
                .thenReturn(List.of());
    }

    /** confirm 写入路径：旧阶段读取/新阶段插入/新任务插入（mock 补齐自增 ID） */
    private void stubConfirmWrites() {
        when(planPhaseMapper.selectVersion(PLAN_ID, 1)).thenReturn(List.of(phaseEntity(1)));
        doAnswer(inv -> {
            ((PlanPhase) inv.getArgument(0)).setId(11L);
            return 1;
        }).when(planPhaseMapper).insertPhase(any(PlanPhase.class));
        doAnswer(inv -> {
            ((PlanTask) inv.getArgument(0)).setId(100L);
            return 1;
        }).when(planTaskMapper).insertReplanTask(any(PlanTask.class));
    }

    private PlanPhase phaseEntity(int seq) {
        PlanPhase phase = new PlanPhase();
        phase.setId((long) seq);
        phase.setPlanId(PLAN_ID);
        phase.setSeq(seq);
        return phase;
    }

    private ReplanConfirmRequest req(String requestId, int baseVersion, String hash, List<Long> cuts) {
        return new ReplanConfirmRequest(requestId, baseVersion, hash, cuts);
    }

    private ReplanLog log(int from, int to, String hash, String requestId,
                          int done, int dispensed, int delayed) {
        ReplanLog log = new ReplanLog();
        log.setFromVersion(from);
        log.setToVersion(to);
        log.setSnapshotHash(hash);
        log.setRequestId(requestId);
        log.setResultDoneCount(done);
        log.setResultDispensedCount(dispensed);
        log.setResultDelayedCount(delayed);
        log.setCutTaskIds(List.of());
        return log;
    }

    /**
     * 一次性 stub preview 全链路读取：统计任务集、树、跳过集、时间记录、容量。
     * cap 传 null 时跳过容量桩（空候选分支不触发容量解析，避免 UnnecessaryStubbing）。
     */
    private void stubPreview(StudyPlan plan, List<PlanTask> treeTasks, List<Long> skippedIds,
                             List<DateMinutesRow> minutes, Integer cap) {
        when(planTaskMapper.selectList(any())).thenReturn(treeTasks);
        when(treeService.loadTree(PLAN_ID, plan.getCurrentVersion()))
                .thenReturn(List.of(phase(1, treeTasks.toArray(new PlanTask[0]))));
        when(statsMapper.selectSkippedPlanTaskIds(PLAN_ID, plan.getCurrentVersion())).thenReturn(skippedIds);
        when(statsMapper.selectStudyMinutesByDate(eq(USER_ID), any(LocalDate.class), eq(today)))
                .thenReturn(minutes);
        if (cap != null) {
            when(capacityProvider.capOf(eq(USER_ID), any(StudyPlan.class), any(LocalDate.class))).thenReturn(cap);
        }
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

    private PhaseWithTasks phase(int seq, PlanTask... tasks) {
        PlanPhase phase = new PlanPhase();
        phase.setId((long) seq);
        phase.setPlanId(PLAN_ID);
        phase.setSeq(seq);
        return new PhaseWithTasks(phase, List.of(tasks));
    }

    private PlanTask task(Long id, String status, int estMinutes, int priority, LocalDate dispensedDate) {
        PlanTask task = new PlanTask();
        task.setId(id);
        task.setPlanId(PLAN_ID);
        task.setVersion(1);
        task.setTitle("任务" + id);
        task.setSubject("科目" + (id % 2));
        task.setEstMinutes(estMinutes);
        task.setPriority(priority);
        task.setStatus(status);
        task.setDispensedDate(dispensedDate);
        return task;
    }

    private PlanTask taskOfVersion(Long id, int version, String status, LocalDateTime createdAt) {
        PlanTask task = task(id, status, 60, 2, null);
        task.setVersion(version);
        task.setCreatedAt(createdAt);
        return task;
    }

    private DateMinutesRow minutesRow(LocalDate date, int minutes) {
        DateMinutesRow row = new DateMinutesRow();
        row.setDate(date);
        row.setMinutes(minutes);
        return row;
    }
}
