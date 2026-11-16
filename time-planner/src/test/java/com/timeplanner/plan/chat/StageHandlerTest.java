package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶段处理器语义规格（《B1 方案》§9 StageHandlerTest）
 * 覆盖：日期全规则（含年末临界）、目标类型映射、每周投入换算与不静默 clamp、slots 版本化校验。
 */
class StageHandlerTest {

    private static final LocalDate BASE = LocalDate.of(2026, 11, 4);

    /* ------------------------------ 日期语义 ------------------------------ */

    @Test
    @DisplayName("绝对日期：四种写法都能解析")
    void absoluteDates() {
        assertEquals(LocalDate.of(2027, 12, 20), ChatDateParser.parse("2027-12-20", BASE));
        assertEquals(LocalDate.of(2027, 1, 5), ChatDateParser.parse("2027/1/5", BASE));
        assertEquals(LocalDate.of(2027, 6, 15), ChatDateParser.parse("2027年6月15日", BASE));
        assertEquals(LocalDate.of(2027, 12, 20), ChatDateParser.parse("2027.12.20", BASE));
    }

    @Test
    @DisplayName("年月/月底：取当月最后一日")
    void monthEnd() {
        assertEquals(LocalDate.of(2027, 12, 31), ChatDateParser.parse("2027年12月", BASE));
        assertEquals(LocalDate.of(2027, 12, 31), ChatDateParser.parse("2027年12月底", BASE));
        assertEquals(LocalDate.of(2027, 12, 31), ChatDateParser.parse("明年12月", BASE));
    }

    @Test
    @DisplayName("无年份月份：本年已过则顺延明年")
    void monthWithoutYear() {
        assertEquals(LocalDate.of(2026, 12, 31), ChatDateParser.parse("12月", BASE));
        assertEquals(LocalDate.of(2027, 1, 31), ChatDateParser.parse("1月", BASE));
        assertEquals(LocalDate.of(2027, 3, 31), ChatDateParser.parse("3月底", BASE));
    }

    @Test
    @DisplayName("年底：当年 12-31；已过则判无效（不自动顺延）")
    void yearEnd() {
        assertEquals(LocalDate.of(2026, 12, 31), ChatDateParser.parse("年底", BASE));
        assertEquals(LocalDate.of(2027, 12, 31), ChatDateParser.parse("明年年底", BASE));

        LocalDate dec31 = LocalDate.of(2026, 12, 31);
        assertNull(ChatDateParser.parseFuture("年底", dec31), "当天不算未来，必须重填");
    }

    @Test
    @DisplayName("不支持的相对表述与非法日期一律 null")
    void unsupported() {
        assertNull(ChatDateParser.parse("下个月", BASE));
        assertNull(ChatDateParser.parse("半年后", BASE));
        assertNull(ChatDateParser.parse("尽快", BASE));
        assertNull(ChatDateParser.parse("年初", BASE));
        assertNull(ChatDateParser.parse("2027-02-30", BASE));
        assertNull(ChatDateParser.parse("2027-13-01", BASE));
        assertNull(ChatDateParser.parse("", BASE));
    }

    @Test
    @DisplayName("必须晚于今天：昨天/今天都无效")
    void mustBeFuture() {
        assertNull(ChatDateParser.parseFuture("2026-11-04", BASE));
        assertNull(ChatDateParser.parseFuture("2026-11-03", BASE));
        assertEquals(LocalDate.of(2026, 11, 5), ChatDateParser.parseFuture("2026-11-05", BASE));
    }

    @Test
    @DisplayName("中文展示格式")
    void formatCn() {
        assertEquals("2027年1月5日", ChatDateParser.formatCn(LocalDate.of(2027, 1, 5)));
    }

    /* ------------------------------ 每周投入 ------------------------------ */

    @Test
    @DisplayName("单位换算：每天 ×7，每周原值，0.5 粒度")
    void hoursConversion() {
        assertEquals(new BigDecimal("14.0"), ChatSlotCodec.toWeekly(new BigDecimal("2"), "DAY"));
        assertEquals(new BigDecimal("14.0"), ChatSlotCodec.toWeekly(new BigDecimal("14"), "WEEK"));
        assertEquals(new BigDecimal("3.5"), ChatSlotCodec.toWeekly(new BigDecimal("0.5"), "DAY"));
        assertNull(ChatSlotCodec.toWeekly(BigDecimal.ZERO, "WEEK"));
        assertNull(ChatSlotCodec.toWeekly(null, "WEEK"));
    }

    @Test
    @DisplayName("范围判定：超范围不 clamp，交给模板要求重填")
    void hoursRange() {
        assertTrue(ChatSlotCodec.validHours(new BigDecimal("0.5")));
        assertTrue(ChatSlotCodec.validHours(new BigDecimal("70")));
        assertFalse(ChatSlotCodec.validHours(new BigDecimal("0.4")));
        assertFalse(ChatSlotCodec.validHours(new BigDecimal("70.5")));
    }

    @Test
    @DisplayName("规则兜底：每天 2 小时 → 每周 14 小时")
    void ruleHours() {
        assertEquals(new BigDecimal("14.0"),
                com.timeplanner.plan.chat.stage.handler.HabitHandler.ruleWeekly("每天 2 小时"));
        assertEquals(new BigDecimal("14.0"),
                com.timeplanner.plan.chat.stage.handler.HabitHandler.ruleWeekly("每周14小时"));
        assertNull(com.timeplanner.plan.chat.stage.handler.HabitHandler.ruleWeekly("尽量多"));
    }

    /* ------------------------------ 目标类型 / 基础水平 ------------------------------ */

    @Test
    @DisplayName("目标类型关键词映射")
    void goalTypeMapping() {
        var exam = com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("想考研上岸");
        assertNotNull(exam);
        assertEquals("POSTGRAD", exam.code());

        var skill = com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("想练吉他");
        assertNotNull(skill);
        assertEquals("OTHER", skill.code());

        assertNull(com.timeplanner.plan.chat.stage.handler.GoalTypeHandler.match("你好"));
    }

    @Test
    @DisplayName("基础水平关键词映射：零基础优先于入门")
    void baseLevelMapping() {
        assertEquals("ZERO", com.timeplanner.plan.chat.stage.handler.AssessHandler.matchLevel("零基础入门"));
        assertEquals("BASIC", com.timeplanner.plan.chat.stage.handler.AssessHandler.matchLevel("刚入门"));
        assertEquals("ADVANCED", com.timeplanner.plan.chat.stage.handler.AssessHandler.matchLevel("比较扎实"));
        assertNull(com.timeplanner.plan.chat.stage.handler.AssessHandler.matchLevel("说不清"));
    }

    /* ------------------------------ slots 编解码 ------------------------------ */

    @Test
    @DisplayName("slots 版本化：未知键丢弃、未来版本按空处理、非法值丢弃")
    void slotsParsing() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("_v", 1);
        raw.put("goalType", "EXAM");
        raw.put("deadline", "2027-12-31");
        raw.put("weeklyHours", "20");
        raw.put("evil", "x");
        raw.put("baseLevel", "NOT_A_LEVEL");

        Map<String, Object> slots = ChatSlotCodec.parse(ChatJson.write(raw));
        assertEquals("EXAM", ChatSlotCodec.goalType(slots));
        assertEquals(LocalDate.of(2027, 12, 31), ChatSlotCodec.deadline(slots));
        assertEquals(new BigDecimal("20"), ChatSlotCodec.weeklyHours(slots));
        assertNull(ChatSlotCodec.baseLevel(slots));
        assertFalse(slots.containsKey("evil"));

        Map<String, Object> future = new LinkedHashMap<>();
        future.put("_v", 99);
        future.put("goalType", "EXAM");
        assertNull(ChatSlotCodec.goalType(ChatSlotCodec.parse(ChatJson.write(future))));
    }

    @Test
    @DisplayName("必填校验：顺序固定，goalDetail 不参与必填")
    void requiredSlots() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, "EXAM", "升学考试");
        ChatSlotCodec.putGoalDetail(slots, "只填了详情");

        List<String> missing = ChatSlotCodec.validateRequiredSlots(slots);
        assertEquals(List.of("title", "subjects", "deadline", "weeklyHours", "baseLevel"), missing);
        assertEquals("计划名称、备考科目、考试日期、每周投入、基础水平", ChatSlotCodec.missingText(missing));

        ChatSlotCodec.putSubjects(slots, List.of("英语"));
        ChatSlotCodec.putDeadline(slots, LocalDate.of(2027, 12, 31));
        ChatSlotCodec.putWeeklyHours(slots, new BigDecimal("14"));
        ChatSlotCodec.putBaseLevel(slots, "BASIC");
        ChatSlotCodec.putTitle(slots, "考研 · 学科教学");
        assertTrue(ChatSlotCodec.validateRequiredSlots(slots).isEmpty());
    }

    @Test
    @DisplayName("科目清洗：去空、去重、限长、限 12 项")
    void subjectSanitize() {
        List<String> raw = new ArrayList<>();
        raw.add(" 英语 ");
        raw.add("英语");
        raw.add("");
        raw.add("x".repeat(80));
        for (int i = 0; i < 20; i++) {
            raw.add("科目" + i);
        }
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putSubjects(slots, raw);
        List<String> got = ChatSlotCodec.subjects(slots);
        assertEquals(12, got.size());
        assertEquals("英语", got.get(0));
        assertEquals(50, got.get(1).length());
    }

    @Test
    @DisplayName("内部标记不外泄：publicView 去掉编辑标记与待确认")
    void publicView() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.setPending(slots, new ChatPendingConfirm("DEADLINE", "2027-12-31", "2027年12月31日"));
        ChatSlotCodec.setReturnSummary(slots, true);

        ChatSessionSnapshotCase.assertInternalHidden(slots);
        Map<String, Object> view = ChatSlotCodec.publicView(slots);
        assertFalse(view.containsKey(ChatSlotCodec.K_PENDING));
        assertFalse(view.containsKey(ChatSlotCodec.K_RETURN_SUMMARY));
        assertTrue(view.containsKey(ChatSlotCodec.K_VERSION));
    }

    /** 仅为本测试提供断言的辅助类，避免多个 assert 混在一处 */
    static final class ChatSessionSnapshotCase {
        static void assertInternalHidden(Map<String, Object> slots) {
            assertNotNull(ChatSlotCodec.pending(slots));
            assertTrue(ChatSlotCodec.returnSummary(slots));
        }
    }
}
