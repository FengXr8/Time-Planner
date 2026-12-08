package com.timeplanner.plan.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.plan.chat.dto.ExamProfile;
import com.timeplanner.plan.chat.dto.ExamSubject;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.service.ExamProfileService;
import com.timeplanner.plan.chat.service.ExamTypeService;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.chat.stage.handler.DiagnosisHandler;
import com.timeplanner.plan.mapper.ExamTypeConfigMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模块 D v2 第六波：诊断网格跟科目走（纯单元）。
 * 规则：配置模块与已确认科目同粒度（名称互相包含）时按科目问（考研动态组合）；
 *      模块更细时保留配置模块（教资）；无科目回退配置。
 */
class DiagnosisDynamicModulesTest {

    private ExamTypeService examTypes;
    private ExamProfileService profiles;
    private DiagnosisHandler handler;

    @BeforeEach
    void setUp() {
        ExamTypeConfigMapper mapper = mock(ExamTypeConfigMapper.class);
        examTypes = new ExamTypeService(mapper, new ObjectMapper());
        profiles = new ExamProfileService(new ObjectMapper());
        handler = new DiagnosisHandler(examTypes, profiles);
        when(mapper.selectActive()).thenReturn(List.of(
                postgradRow(), teacherRow(), cetRow()));
    }

    @Test
    @DisplayName("考研学科数学（不考数学）：网格问已确认四科，不问配置里的“数学”")
    void postgradGridFollowsConfirmedSubjects() {
        Map<String, Object> slots = baseSlots("POSTGRAD", "考研 学科数学");
        List<String> confirmed = List.of("政治", "英语二", "333 教育综合", "专业课二");

        var modules = runDiagnosis(slots, "POSTGRAD", confirmed);

        assertEquals(confirmed, modules);
        assertFalse(modules.contains("数学"));
    }

    @Test
    @DisplayName("考研考数学：网格按用户确认的四科（含数学/专业课命名差异）")
    void postgradGridKeepsUserNaming() {
        Map<String, Object> slots = baseSlots("POSTGRAD", "考研 408");
        List<String> confirmed = List.of("政治", "英语一", "数学一", "专业课 408");

        var modules = runDiagnosis(slots, "POSTGRAD", confirmed);

        assertEquals(confirmed, modules);
    }

    @Test
    @DisplayName("教资回归：配置模块比科目更细，网格仍按配置（职业理念/法规/原理/能力）")
    void teacherGridKeepsConfigModules() {
        Map<String, Object> slots = baseSlots("CERT", "教资笔试");
        List<String> confirmed = List.of("综合素质", "教育知识与能力");

        var modules = runDiagnosis(slots, "CERT", confirmed);

        assertEquals(List.of("职业理念", "教育法律法规", "教育基础知识和基本原理", "基本能力"), modules);
    }

    @Test
    @DisplayName("四六级回归：科目与模块同名，网格按科目（与配置完全一致）")
    void cetGridUnchanged() {
        Map<String, Object> slots = baseSlots("CERT", "四级");
        List<String> confirmed = List.of("听力", "阅读", "写作与翻译");

        var modules = runDiagnosis(slots, "CERT", confirmed);

        assertEquals(confirmed, modules);
    }

    @Test
    @DisplayName("科目未确认时回退配置模块（诊断一定在 SUBJECT_CONFIRM 之后）")
    void emptySubjectsFallBackToConfig() {
        Map<String, Object> slots = baseSlots("POSTGRAD", "考研");

        var modules = runDiagnosis(slots, "POSTGRAD", List.of());

        assertEquals(List.of("政治", "英语", "数学", "专业课"), modules);
        assertTrue(ChatStage.DIAGNOSIS.ordinal() > ChatStage.SUBJECT_CONFIRM.ordinal());
        assertEquals(ChatStage.DIAGNOSIS, handler.stage());
    }

    /* ------------------------------ 辅助 ------------------------------ */

    @SuppressWarnings("unchecked")
    private List<String> runDiagnosis(Map<String, Object> slots, String goalType, List<String> subjects) {
        ExamProfile profile = ExamProfile.empty(goalType);
        List<ExamSubject> list = new ArrayList<>();
        for (String name : subjects) {
            list.add(ExamSubject.manual(name));
        }
        profile.setSubjects(list);

        PlanChatSession session = mock(PlanChatSession.class);
        when(session.getStage()).thenReturn(ChatStage.DIAGNOSIS.name());
        when(session.getExamProfileJson()).thenReturn(profiles.write(profile));

        Turn turn = new Turn(session, slots, "", false, LocalDate.now());
        turn.stage(ChatStage.DIAGNOSIS);
        handler.handle(turn);

        Map<String, Object> view = ChatSlotCodec.examView(turn.slots());
        assertNotNull(view);
        return (List<String>) view.get("diagnosisModules");
    }

    private static Map<String, Object> baseSlots(String goalType, String detail) {
        Map<String, Object> slots = ChatSlotCodec.empty();
        ChatSlotCodec.putGoalType(slots, goalType, goalType.equals("POSTGRAD") ? "考研" : "资格证书");
        ChatSlotCodec.putTitle(slots, detail);
        ChatSlotCodec.putGoalDetail(slots, detail);
        return slots;
    }

    private static Map<String, Object> postgradRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "POSTGRAD");
        r.put("exam_code", "POSTGRAD_DEFAULT");
        r.put("display_name", "全国硕士研究生招生考试");
        r.put("required_fields", "[]");
        r.put("optional_fields", "[]");
        r.put("subject_suggestion", "[\"政治\",\"英语\",\"数学\",\"专业课\"]");
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "[]");
        r.put("diagnosis_modules", "[\"政治\",\"英语\",\"数学\",\"专业课\"]");
        r.put("syllabus", "{}");
        r.put("dialogue_budget", 14);
        return r;
    }

    private static Map<String, Object> teacherRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", "CERT_TEACHER");
        r.put("display_name", "教师资格证");
        r.put("required_fields", "[\"stage\"]");
        r.put("optional_fields", "[\"subject\"]");
        r.put("subject_suggestion", null);
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "[]");
        r.put("diagnosis_modules", "[\"职业理念\",\"教育法律法规\",\"教育基础知识和基本原理\",\"基本能力\"]");
        r.put("syllabus", "{}");
        r.put("dialogue_budget", 15);
        return r;
    }

    private static Map<String, Object> cetRow() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("target_type", "CERT");
        r.put("exam_code", "CET_4");
        r.put("display_name", "大学英语四级考试");
        r.put("required_fields", "[]");
        r.put("optional_fields", "[]");
        r.put("subject_suggestion", "[\"听力\",\"阅读\",\"写作与翻译\"]");
        r.put("prompt_template_code", "EXAM_PLAN");
        r.put("dimensions", "[]");
        r.put("diagnosis_modules", "[\"听力\",\"阅读\",\"写作与翻译\"]");
        r.put("syllabus", "{}");
        r.put("dialogue_budget", 12);
        return r;
    }
}
