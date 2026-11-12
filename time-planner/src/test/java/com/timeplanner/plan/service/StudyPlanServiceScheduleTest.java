package com.timeplanner.plan.service;

import com.timeplanner.common.BizException;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.plan.dto.PlanScheduleVO;
import com.timeplanner.plan.dispatch.DispatchService;
import com.timeplanner.plan.entity.PlanTask;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.PlanTaskMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.replan.service.ReplanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行情况排期明细单测（模块 E）
 * 覆盖日期分组、延期/待排分流、空态、归属校验与版本口径。
 */
@ExtendWith(MockitoExtension.class)
class StudyPlanServiceScheduleTest {

    private static final Long USER_ID = 1L;
    private static final Long PLAN_ID = 66L;
    private static final Integer VERSION = 2;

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
    private DispatchService dispatchService;

    @Mock
    private ReplanService replanService;

    private StudyPlanService service;
    private StudyPlan plan;

    @BeforeEach
    void setUp() {
        service = new StudyPlanService(studyPlanMapper, planTaskMapper, categoryMapper,
                generateService, treeService, dispatchService, replanService, "rule");
        plan = new StudyPlan();
        plan.setId(PLAN_ID);
        plan.setUserId(USER_ID);
        plan.setStatus(StudyPlan.STATUS_CONFIRMED);
        plan.setCurrentVersion(VERSION);
    }

    @Test
    @DisplayName("按 dispensedDate 分组，合计分钟与首末日期正确")
    void groupsTasksByDate() {
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(planTaskMapper.selectScheduleTasks(PLAN_ID, VERSION)).thenReturn(List.of(
                task(1L, "任务A", PlanTask.STATUS_DISPENSED, LocalDate.of(2026, 11, 10), 30),
                task(2L, "任务B", PlanTask.STATUS_DONE, LocalDate.of(2026, 11, 10), 20),
                task(3L, "任务C", PlanTask.STATUS_DISPENSED, LocalDate.of(2026, 11, 11), 40)));

        PlanScheduleVO vo = service.schedule(USER_ID, PLAN_ID);

        assertThat(vo.getPlanStatus()).isEqualTo(StudyPlan.STATUS_CONFIRMED);
        assertThat(vo.getDays()).hasSize(2);
        assertThat(vo.getDays().get(0).getDate()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(vo.getDays().get(0).getTotalMinutes()).isEqualTo(50);
        assertThat(vo.getDays().get(0).getTasks()).extracting(PlanScheduleVO.TaskItem::getPlanTaskId)
                .containsExactly(1L, 2L);
        assertThat(vo.getDays().get(1).getTotalMinutes()).isEqualTo(40);
        assertThat(vo.getFirstDate()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(vo.getLastDate()).isEqualTo(LocalDate.of(2026, 11, 11));
        assertThat(vo.getDelayed()).isEmpty();
        assertThat(vo.getPending()).isEmpty();
    }

    @Test
    @DisplayName("延期与待排单列，不进入日期分组（不看残留日期）")
    void separatesDelayedAndPending() {
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(planTaskMapper.selectScheduleTasks(PLAN_ID, VERSION)).thenReturn(List.of(
                task(1L, "已排", PlanTask.STATUS_DISPENSED, LocalDate.of(2026, 11, 10), 30),
                task(2L, "延期", PlanTask.STATUS_DELAYED, LocalDate.of(2026, 11, 1), 25),
                task(3L, "待排", PlanTask.STATUS_PENDING, null, 15)));

        PlanScheduleVO vo = service.schedule(USER_ID, PLAN_ID);

        assertThat(vo.getDays()).hasSize(1);
        assertThat(vo.getDelayed()).extracting(PlanScheduleVO.TaskItem::getTitle).containsExactly("延期");
        assertThat(vo.getPending()).extracting(PlanScheduleVO.TaskItem::getTitle).containsExactly("待排");
        assertThat(vo.getFirstDate()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(vo.getLastDate()).isEqualTo(LocalDate.of(2026, 11, 10));
    }

    @Test
    @DisplayName("草稿计划无已下发任务：days 为空、待排满员")
    void draftPlanHasNoTimeline() {
        plan.setStatus(StudyPlan.STATUS_DRAFT);
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(planTaskMapper.selectScheduleTasks(PLAN_ID, VERSION)).thenReturn(List.of(
                task(1L, "任务A", PlanTask.STATUS_PENDING, null, 30),
                task(2L, "任务B", PlanTask.STATUS_PENDING, null, 30)));

        PlanScheduleVO vo = service.schedule(USER_ID, PLAN_ID);

        assertThat(vo.getPlanStatus()).isEqualTo(StudyPlan.STATUS_DRAFT);
        assertThat(vo.getDays()).isEmpty();
        assertThat(vo.getFirstDate()).isNull();
        assertThat(vo.getLastDate()).isNull();
        assertThat(vo.getPending()).hasSize(2);
    }

    @Test
    @DisplayName("非本人计划拒绝访问且不查询任务")
    void rejectsForeignPlan() {
        StudyPlan foreign = new StudyPlan();
        foreign.setId(PLAN_ID);
        foreign.setUserId(999L);
        foreign.setStatus(StudyPlan.STATUS_CONFIRMED);
        foreign.setCurrentVersion(VERSION);
        when(studyPlanMapper.selectById(PLAN_ID)).thenReturn(foreign);

        assertThatThrownBy(() -> service.schedule(USER_ID, PLAN_ID))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("计划不存在或无权限");
        verify(planTaskMapper, never()).selectScheduleTasks(anyLong(), anyInt());
    }

    private PlanScheduleVO.TaskItem task(Long id, String title, String status,
                                         LocalDate date, int minutes) {
        PlanScheduleVO.TaskItem item = new PlanScheduleVO.TaskItem();
        item.setPlanTaskId(id);
        item.setTitle(title);
        item.setStatus(status);
        item.setDispensedDate(date);
        item.setEstMinutes(minutes);
        item.setPriority(2);
        return item;
    }
}
