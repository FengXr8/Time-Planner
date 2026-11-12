package com.timeplanner.admin.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 编辑提示词模板请求
 */
@Data
public class PromptTemplateUpdateRequest {
    /** 模板正文（含 {占位符}） */
    @NotBlank(message = "模板正文不能为空")
    private String templateText;

    private String remark;
}
