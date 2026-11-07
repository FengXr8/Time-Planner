package com.timeplanner.plan.chat.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 当前阶段的结构化控件描述（前端 StageControl.vue 的唯一渲染依据）
 * control 闭集：CHIPS / CHOICE_LIST / SUBJECT_EDITOR / DATE_PICKER / NUMBER / TEXTAREA / SUMMARY / NONE
 * 与前端 chatText.js 的 FALLBACK_VIEW 完全同构 —— 后端下发后前端不再走兜底。
 */
@Data
public class ChatView {

    private String control;
    private Boolean multi;
    private List<ChatOption> options;
    private String opKind;
    private Map<String, Object> payload;
    private String placeholder;
    private Integer maxLength;
    private String unit;
    private BigDecimal min;
    private BigDecimal max;
    private BigDecimal step;
    private Boolean allowSkip;

    public static ChatView none() {
        ChatView v = new ChatView();
        v.setControl("NONE");
        return v;
    }

    public static ChatView chips(List<ChatOption> options) {
        ChatView v = new ChatView();
        v.setControl("CHIPS");
        v.setMulti(false);
        v.setOptions(options);
        return v;
    }

    public static ChatView choiceList(List<ChatOption> options) {
        ChatView v = new ChatView();
        v.setControl("CHOICE_LIST");
        v.setOptions(options);
        return v;
    }

    public static ChatView subjectEditor() {
        ChatView v = new ChatView();
        v.setControl("SUBJECT_EDITOR");
        return v;
    }

    public static ChatView datePicker() {
        ChatView v = new ChatView();
        v.setControl("DATE_PICKER");
        return v;
    }

    public static ChatView number(String unit, BigDecimal min, BigDecimal max, BigDecimal step, List<String> quick) {
        ChatView v = new ChatView();
        v.setControl("NUMBER");
        v.setUnit(unit);
        v.setMin(min);
        v.setMax(max);
        v.setStep(step);
        v.setOptions(quick.stream().map(h -> new ChatOption(h, h + " 小时/周", null, null)).toList());
        return v;
    }

    public static ChatView textarea(int maxLength, boolean allowSkip) {
        ChatView v = new ChatView();
        v.setControl("TEXTAREA");
        v.setMaxLength(maxLength);
        v.setAllowSkip(allowSkip);
        return v;
    }

    public static ChatView summary() {
        ChatView v = new ChatView();
        v.setControl("SUMMARY");
        return v;
    }
}
