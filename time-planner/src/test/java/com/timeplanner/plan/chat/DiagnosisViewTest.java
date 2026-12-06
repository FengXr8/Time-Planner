package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageTexts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模块 D v2 第三波：诊断网格控件下发（纯单元）。
 * 模块清单、三态取值、已选回显全部由后端下发，前端不硬编码。
 */
class DiagnosisViewTest {

    @Test
    @DisplayName("DIAGNOSIS：配置了诊断模块 → DIAGNOSIS_GRID + 模块/三态/已选载荷")
    void diagnosisGridPayload() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putExamView(slots, Map.of("diagnosisModules",
                List.of("职业理念", "教育法律法规", "基本能力")));
        ChatSlotCodec.putModuleDiagnosis(slots, "职业理念:较熟");

        var view = ChatViews.of(ChatStage.DIAGNOSIS, slots, null);

        assertEquals("DIAGNOSIS_GRID", view.getControl());
        assertEquals(List.of("职业理念", "教育法律法规", "基本能力"), view.getPayload().get("modules"));
        assertEquals(StageTexts.DIAGNOSIS_STATES, view.getPayload().get("states"));
        assertEquals("职业理念:较熟", view.getPayload().get("selected"));
        assertEquals(3, view.getOptions().size());
    }

    @Test
    @DisplayName("DIAGNOSIS：无诊断模块配置 → 不下发网格（阶段静默跳过）")
    void noModulesMeansNoGrid() {
        Map<String, Object> slots = ChatSlotCodec.empty();
        slots.put("_examView", Map.of("diagnosisModules", List.of()));

        var view = ChatViews.of(ChatStage.DIAGNOSIS, slots, null);

        assertEquals("NONE", view.getControl());
        assertNull(view.getPayload());
    }

    @Test
    @DisplayName("诊断三态由 StageTexts 定义，顺序即由弱到强")
    void statesOrderedWeakToStrong() {
        assertEquals(List.of("没学过", "学过忘了", "较熟"), StageTexts.DIAGNOSIS_STATES);
        assertTrue(StageTexts.DIAGNOSIS_ASK.contains("掌握程度"));
    }
}
