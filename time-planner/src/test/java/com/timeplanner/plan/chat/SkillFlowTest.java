package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.AssessHandler;
import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.entity.StudyPlan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第三波轨道 B：SKILL 最小实现（纯单元）。
 * 覆盖：练习频率槽位读写、ASSESS 阶段追问与解析、SKILL 视图切换、{practiceFrequency} 占位符。
 */
class SkillFlowTest {

    private final AssessHandler handler = new AssessHandler();

    @Test
    @DisplayName("SKILL 未填频率：ASSESS 视图先给频率选项，不显示基础水平")
    void skillAsksPracticeFrequencyFirst() {        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "OTHER", "其他学习目标");
        ChatSlotCodec.putBaseLevel(slots, "BASIC");

        var view = ChatViews.of(ChatStage.ASSESS, slots, null);

        assertEquals("CHOICE_LIST", view.getControl());
        assertEquals("PRACTICE_FREQUENCY", view.getPayload().get("mode"));
        assertEquals(StageTexts.PRACTICE_FREQUENCY_OPTIONS, view.getPayload().get("options"));
    }

    @Test
    @DisplayName("EXAM 场景不追问频率，ASSESS 仍是基础水平选项")
    void examSkipsPracticeFrequency() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "EXAM", "应试备考");

        var view = ChatViews.of(ChatStage.ASSESS, slots, null);

        assertEquals("CHOICE_LIST", view.getControl());
        assertNull(view.getPayload());
    }

    @Test
    @DisplayName("SKILL 回答频率：口语「隔天」归一到配置选项「隔日」，阶段停在 ASSESS")
    void skillWritesFrequencyAndStaysInAssess() {
        Turn turn = skillTurn("隔天练一次");

        handler.handle(turn);

        assertEquals("隔日", ChatSlotCodec.practiceFrequency(turn.slots()));
        assertEquals(ChatStage.ASSESS, turn.stage());
        assertEquals(StageTexts.practiceFrequencyOk("隔日"), turn.lines().get(0).content());
    }

    @Test
    @DisplayName("频率已填后按原逻辑采集基础水平并推进 MATERIAL")
    void levelCollectedAfterFrequency() {
        Turn turn = skillTurn("零基础");
        ChatSlotCodec.putPracticeFrequency(turn.slots(), "每日");

        handler.handle(turn);

        assertEquals("ZERO", ChatSlotCodec.baseLevel(turn.slots()));
        assertEquals(ChatStage.MATERIAL, turn.stage());
    }

    @Test
    @DisplayName("「跳过/都行」按每日兜底，不会卡在频率问题")
    void skipMeansDaily() {
        assertEquals("每日", AssessHandler.matchPracticeFrequency("跳过吧"));
        assertEquals("每日", AssessHandler.matchPracticeFrequency("都行"));
        assertEquals("周末集中", AssessHandler.matchPracticeFrequency("周末集中练"));
        assertNull(AssessHandler.matchPracticeFrequency("不知道说什么"));
    }

    @Test
    @DisplayName("频率槽位随 exam_dimensions 落库，并渲染 {practiceFrequency} 占位符")
    void frequencyPersistsAndRenders() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putPracticeFrequency(slots, "周末集中");
        assertEquals(Map.of("practiceFrequency", "周末集中"), ChatSlotCodec.examDimensions(slots));

        StudyPlan plan = new StudyPlan();
        plan.setId(1L);
        plan.setUserId(1L);
        plan.setTitle("练琴");
        plan.setGoalType(StudyPlan.GOAL_TYPE_SKILL);
        plan.setDeadline(LocalDate.now().plusDays(60));
        plan.setWeeklyHours(new BigDecimal("7"));
        plan.setBaseLevel(StudyPlan.BASE_BASIC);
        plan.setSubjects(List.of("钢琴"));
        plan.setExamDimensions(Map.of("practiceFrequency", "周末集中"));

        PlanContext ctx = PlanContext.from(plan);
        assertEquals("周末集中", ctx.practiceFrequency());
        assertEquals("周末集中", ctx.toMap().get("practiceFrequency"));
        assertEquals("SKILL", ctx.scene());

        // 槽位清洗：超长截断、空白清除
        Map<String, Object> dirty = ChatSlotCodec.empty();
        ChatSlotCodec.putPracticeFrequency(dirty, "  ");
        assertNull(ChatSlotCodec.practiceFrequency(dirty));
        assertNotNull(ChatSlotCodec.parse(ChatSlotCodec.toJson(slots)).get("practiceFrequency"));
    }

    private static Turn skillTurn(String text) {
        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(ChatStage.ASSESS.name());
        when(session.getExamProfileJson()).thenReturn(null);
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "OTHER", "其他学习目标");
        return new Turn(session, slots, text, false, LocalDate.now());
    }
}
