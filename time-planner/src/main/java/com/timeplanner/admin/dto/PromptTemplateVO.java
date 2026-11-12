package com.timeplanner.admin.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 提示词模板展示对象
 */
@Data
public class PromptTemplateVO {
    private Long id;
    private String code;
    private Integer version;
    private String scene;
    private String templateText;
    private String strategyGroup;
    private Integer isActive;
    private String remark;
    private LocalDateTime createdAt;
}
