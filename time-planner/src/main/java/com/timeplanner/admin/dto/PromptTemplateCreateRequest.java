package com.timeplanner.admin.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 新建提示词模板版本请求
 */
@Data
public class PromptTemplateCreateRequest {
    /** 模板编码：EXAM_PLAN / SKILL_PLAN / REPLAN */
    @NotBlank(message = "请选择模板编码")
    private String code;

    /** 场景：EXAM / SKILL / REPLAN */
    @NotBlank(message = "请选择场景")
    private String scene;

    /** 模板正文（含 {占位符}） */
    @NotBlank(message = "模板正文不能为空")
    private String templateText;

    /** 实验分组 S1~S4（业务模板为 NULL） */
    private String strategyGroup;

    private String remark;
}
