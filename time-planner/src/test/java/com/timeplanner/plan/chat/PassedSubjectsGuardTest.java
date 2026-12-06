package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.entity.PlanChatMessage;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.service.ExamDimensionFlow;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * subjects 空集防御（v2 收尾 backlog 修 1）。
 * 落库科目 = 确认科目 − 已过科目；相减为空（用户已过全部科目）时不允许生成空科目计划。
 * 双拦截：ChatConfirmOps 提交维度时当场拒绝并重选（主路径）；
 *         PlanChatGenerateService.prepare 落库前兜底（旧会话数据）。
 */
class PassedSubjectsGuardTest {

    private ExamTypeService examTypes;
    private ExamProfileService profiles;
    private ExamDimensionFlow flow;

    private PlanChatSessionMapper sessionMapper;
    private PlanChatMessageMapper messageMapper;
    private StudyPlanMapper planMapper;

    @BeforeEach
    void setUp() {
        ExamTypeConfigMapper mapper = mock(ExamTypeConfigMapper.class);
        examTypes = new ExamTypeService(mapper, new ObjectMapper());
        profiles = new ExamProfileService(new ObjectMapper());
        flow = new ExamDimensionFlow(examTypes);
        when(mapper.selectActive()).thenReturn(List.of(teacherRow()));
        sessionMapper = mock(PlanChatSessionMapper.class);
        messageMapper = mock(PlanChatMessageMapper.class);
        planMapper = mock(StudyPlanMapper.class);
    }

    /* ------------------------------ 纯函数 ------------------------------ */

    @Test
    @DisplayName("subjectsExcludingPassed：全部已过返回空列表；部分已过剔除；空已过原样")
    void allPassedYieldsEmpty() {
        List<String> subjects = List.of("综合素质", "教育教学知识与能力");

        assertTrue(ChatSlotCodec.subjectsExcludingPassed(subjects, "综合素质、教育教学知识与能力").isEmpty());
        assertEquals(List.of("教育教学知识与能力"),
                ChatSlotCodec.subjectsExcludingPassed(subjects, "科目一 综合素质"));
        assertEquals(subjects, ChatSlotCodec.subjectsExcludingPassed(subjects, ""));
    }

    /* ------------------------------ 主拦截：维度提交 ------------------------------ */

    @Test
    @DisplayName("全选已过科目：当场拒绝 + 清空该维度 + 重问已过科目，不推进")
    void rejectAllPassedOnSubmit() {
        ChatConfirmOps ops = new ChatConfirmOps(examTypes, profiles, flow);
        Turn turn = turnAtExamProfile();
        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("stage", "小学"));
        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("examScope", "笔试"));

        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("passedSubjects", "综合素质、教育教学知识与能力"));

        assertEquals(ChatStage.EXAM_PROFILE, turn.stage());
        assertEquals(StageTexts.PASSED_COVERS_ALL, turn.lines().get(2).content());
        String passed = ChatSlotCodec.passedSubjects(turn.slots());
        assertTrue(passed == null || passed.isBlank());
        Map<String, Object> view = ChatSlotCodec.examView(turn.slots());
        assertNotNull(view);
        @SuppressWarnings("unchecked")
        Map<String, Object> pending = (Map<String, Object>) view.get("pendingDimension");
        assertNotNull(pending);
        assertEquals("passedSubjects", pending.get("key"));
    }

    @Test
    @DisplayName("部分已过：正常放行并追问目标强度")
    void acceptPartialPassed() {
        ChatConfirmOps ops = new ChatConfirmOps(examTypes, profiles, flow);
        Turn turn = turnAtExamProfile();
        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("stage", "小学"));
        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("examScope", "笔试"));

        ops.apply(turn, "SET_EXAM_DIMENSIONS", Map.of("passedSubjects", "综合素质"));

        assertEquals("综合素质", ChatSlotCodec.passedSubjects(turn.slots()));
        assertEquals(StageTexts.INTENSITY_ASK, turn.lines().get(2).content());
    }

    /* ------------------------------ 兜底：prepare 落库前 ------------------------------ */

    @Test
    @DisplayName("prepare 兜底：全过旧会话回跳 EXAM_PROFILE，零计划落库")
    void prepareRejectsAllPassed() {
        Map<String, Object> slots = completeSlots();
        ChatSlotCodec.putPassedSubjects(slots, "综合素质、教育教学知识与能力");
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(summarySession(slots));
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertEquals(StageTexts.PASSED_COVERS_ALL, out.error());
        assertFalse(out.launch());
        verify(planMapper, never()).insert(any(StudyPlan.class));
        verify(sessionMapper).casUpdate(eq(1L), eq(3), eq(ChatStage.EXAM_PROFILE.name()),
                anyString(), any(), eq(PlanChatSession.STATUS_OPEN), eq(0), eq(0), eq(1));
        verify(messageMapper).insert(any(PlanChatMessage.class));
    }

    @Test
    @DisplayName("prepare 正常路径：部分已过时落库科目为剔除后的待考科目")
    void prepareCreatesWithRemainingSubjects() {
        Map<String, Object> slots = completeSlots();
        ChatSlotCodec.putPassedSubjects(slots, "综合素质");
        when(sessionMapper.selectByIdForUpdate(1L)).thenReturn(summarySession(slots));
        when(sessionMapper.casUpdate(anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyInt(), anyInt(), anyInt())).thenReturn(1);

        PlanChatGenerateService.Outcome out = generateService().prepare(2L, 1L);

        assertTrue(out.launch());
        ArgumentCaptor<StudyPlan> captor = ArgumentCaptor.forClass(StudyPlan.class);
        verify(planMapper).insert(captor.capture());
        assertEquals(List.of("教育教学知识与能力"), captor.getValue().getSubjects());
    }

    /* ------------------------------ 测试数据 ------------------------------ */

    private PlanChatGenerateService generateService() {
        return new PlanChatGenerateService(sessionMapper, messageMapper, planMapper, 20);
    }

    private static Turn turnAtExamProfile() {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(ChatStage.EXAM_PROFILE.name());
        when(session.getExamProfileJson()).thenReturn(null);
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "CERT", "资格证书");
        ChatSlotCodec.putTitle(slots, "教资笔试");
        ChatSlotCodec.putGoalDetail(slots, "教资笔试");
        return new Turn(session, slots, "", false, LocalDate.now());
    }

    private static Map<String, Object> completeSlots() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "CERT", "资格证书");
        ChatSlotCodec.putTitle(slots, "教资笔试");
        ChatSlotCodec.putSubjects(slots, List.of("综合素质", "教育教学知识与能力"));
        ChatSlotCodec.putDeadline(slots, LocalDate.now().plusDays(60));
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("14"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        return slots;
    }

    private static PlanChatSession summarySession(Map<String, Object> slots) {
        PlanChatSession s = new PlanChatSession();
        s.setId(1L);
        s.setUserId(2L);
        s.setStatus(PlanChatSession.STATUS_OPEN);
        s.setStage(ChatStage.SUMMARY_CONFIRM.name());
        s.setSlots(ChatSlotCodec.toJson(slots));
        s.setVersion(3);
        s.setMsgCount(1);
        s.setDegraded(0);
        s.setDegradeStreak(0);
        return s;
    }

    /** 与 ExamTeacherScenarioTest 一致的精简教资配置行 */
    private static Map<String, Object> teacherRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", "CERT_TEACHER");
        r.put("display_name", "教师资格证");
        r.put("required_fields", "[\"stage\"]");
        r.put("optional_fields", "[\"subject\"]");
        r.put("subject_suggestion", null);
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "["
                + "{\"key\":\"stage\",\"label\":\"学段\",\"options\":[\"幼儿园\",\"小学\",\"初中\",\"高中\"],\"multi\":false},"
                + "{\"key\":\"examScope\",\"label\":\"备考段\",\"options\":[\"笔试\",\"面试\",\"全流程\"],\"multi\":false},"
                + "{\"key\":\"passedSubjects\",\"label\":\"已过科目\",\"options\":[\"科目一 综合素质\"],\"multi\":true},"
                + "{\"key\":\"intensity\",\"label\":\"目标强度\",\"options\":[\"全过\",\"分科求稳\"],\"multi\":false}"
                + "]");
        r.put("diagnosis_modules", "[\"职业理念\",\"教育法律法规\",\"基本能力\"]");
        r.put("syllabus", "{}");
        r.put("dialogue_budget", 15);
        return r;
    }
}
