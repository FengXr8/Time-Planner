package com.timeplanner.plan.chat.service;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.StageTexts;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * EXAM 专属维度的逐问流程（模块 D v2 第二波）。
 * <p>
 * 只做四件事：按 exam_type_config.dimensions 的声明顺序找下一个未填维度；写入单个维度值；
 * 生成前端渲染载荷；给出问句。维度 key / label / 选项全部来自配置，本类不硬编码任何考试取值。
 * <p>
 * 与 ExamProfileHandler（阶段进入）和 ChatConfirmOps（控件提交）共用，保证两条入口问句一致。
 */
@Service
public class ExamDimensionFlow {

    /** 当前待问维度 */
    public record Pending(String key, String label, List<String> options, boolean multi) {
    }

    private final ExamTypeService examTypes;

    public ExamDimensionFlow(ExamTypeService examTypes) {
        this.examTypes = examTypes;
    }

    /** 配置声明顺序里第一个未填维度；全部已填或配置为空返回 null */
    public Pending next(ExamTypeService.ExamTypeConfig config,
                        Map<String, Object> slots, Map<String, String> fields) {
        if (config == null || config.dimensions() == null) {
            return null;
        }
        for (ExamTypeService.Dimension dimension : config.dimensions()) {
            if (isFilled(dimension.key(), slots, fields)) {
                continue;
            }
            return new Pending(dimension.key(), dimension.label(),
                    optionsOf(config, dimension, fields), dimension.multi());
        }
        return null;
    }

    /**
     * 是否已填。未在固定槽位登记的 key 走配置声明的通用维度容器（如 CET 的 history），
     * 因此新增维度只需在 exam_type_config.dimensions 里声明，代码零改动。
     */
    private boolean isFilled(String key, Map<String, Object> slots, Map<String, String> fields) {
        return switch (key) {
            case ChatSlotCodec.STAGE -> has(ChatSlotCodec.stage(slots))
                    || has(fields == null ? null : fields.get("stage"));
            case ChatSlotCodec.EXAM_SCOPE -> has(ChatSlotCodec.examScope(slots));
            case ChatSlotCodec.PASSED_SUBJECTS -> has(ChatSlotCodec.passedSubjects(slots));
            case ChatSlotCodec.INTENSITY -> has(ChatSlotCodec.intensity(slots));
            default -> has(ChatSlotCodec.extraDim(slots, key));
        };
    }

    /** 写入单个维度；stage 同时回写 exam_profile.fields，供科目建议按学段映射 */
    public boolean write(String key, String value, Map<String, Object> slots, Map<String, String> fields) {
        switch (key == null ? "" : key) {
            case ChatSlotCodec.STAGE -> {
                ChatSlotCodec.putStage(slots, value);
                if (fields != null && has(value)) {
                    fields.put("stage", value.trim());
                }
            }
            case ChatSlotCodec.EXAM_SCOPE -> ChatSlotCodec.putExamScope(slots, value);
            case ChatSlotCodec.PASSED_SUBJECTS -> ChatSlotCodec.putPassedSubjects(slots, value);
            case ChatSlotCodec.INTENSITY -> ChatSlotCodec.putIntensity(slots, value);
            default -> ChatSlotCodec.putExtraDim(slots, key, value);
        }
        return true;
    }

    /** 备考段仅支持笔试；面试/全流程在 v2 明确拒绝（话术见 StageTexts） */
    public static boolean scopeSupported(String scope) {
        if (scope == null || scope.isBlank()) {
            return true;
        }
        String s = scope.trim();
        return !s.contains("面试") && !s.contains("全流程");
    }

    /** 问句：专用话术优先，未知维度走通用模板 */
    public String askText(Pending pending) {
        return switch (pending.key()) {
            case ChatSlotCodec.STAGE -> StageTexts.STAGE_ASK;
            case ChatSlotCodec.EXAM_SCOPE -> StageTexts.EXAM_SCOPE_ASK;
            case ChatSlotCodec.PASSED_SUBJECTS -> StageTexts.PASSED_SUBJECTS_ASK;
            case ChatSlotCodec.INTENSITY -> StageTexts.INTENSITY_ASK;
            default -> StageTexts.examDimensionAsk(pending.label());
        };
    }

    /** 并入 _examView 的维度载荷（前端按 options 渲染选项） */
    public Map<String, Object> viewPending(Pending pending) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", pending.key());
        m.put("label", pending.label());
        m.put("options", pending.options());
        m.put("multi", pending.multi());
        return m;
    }

    /**
     * 选项：已过科目按已选学段收敛（幼/小无科目三），其余维度直接用配置声明；
     * 学段未选或映射为空时回退配置全集。
     */
    private List<String> optionsOf(ExamTypeService.ExamTypeConfig config,
                                   ExamTypeService.Dimension dimension, Map<String, String> fields) {
        List<String> declared = dimension.options() == null ? List.of() : dimension.options();
        if (!ChatSlotCodec.PASSED_SUBJECTS.equals(dimension.key()) || fields == null) {
            return declared;
        }
        List<String> byStage = examTypes.subjectSuggestion(config, fields);
        return byStage == null || byStage.isEmpty() ? declared : byStage;
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }
}
