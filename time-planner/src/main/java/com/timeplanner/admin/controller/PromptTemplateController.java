package com.timeplanner.admin.controller;

import com.timeplanner.admin.dto.PromptTemplateCreateRequest;
import com.timeplanner.admin.dto.PromptTemplateUpdateRequest;
import com.timeplanner.admin.dto.PromptTemplateVO;
import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.service.PromptTemplateService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 提示词模板管理（模块 G 系统支撑）
 * 权限：llm:config（仅管理员）
 */
@RestController
@RequestMapping("/api/admin/prompt-templates")
@RequirePermission("llm:config")
public class PromptTemplateController {

    private final PromptTemplateService templateService;

    public PromptTemplateController(PromptTemplateService templateService) {
        this.templateService = templateService;
    }

    /** 列表（按 code + version 排序） */
    @GetMapping
    public Result<List<PromptTemplateVO>> list() {
        return Result.ok(templateService.listAll().stream().map(this::toVO).toList());
    }

    /** 详情 */
    @GetMapping("/{id}")
    public Result<PromptTemplateVO> detail(@PathVariable Long id) {
        PromptTemplate tpl = templateService.getById(id);
        return Result.ok(tpl == null ? null : toVO(tpl));
    }

    /** 新建版本 */
    @PostMapping
    public Result<PromptTemplateVO> create(@Valid @RequestBody PromptTemplateCreateRequest req) {
        return Result.ok(toVO(templateService.createVersion(req)));
    }

    /** 编辑模板正文与备注 */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
                               @Valid @RequestBody PromptTemplateUpdateRequest req) {
        templateService.update(id, req);
        return Result.ok();
    }

    /** 激活指定版本（同 code 下互斥） */
    @PutMapping("/{id}/activate")
    public Result<Void> activate(@PathVariable Long id) {
        templateService.activate(id);
        return Result.ok();
    }

    private PromptTemplateVO toVO(PromptTemplate tpl) {
        PromptTemplateVO vo = new PromptTemplateVO();
        vo.setId(tpl.getId());
        vo.setCode(tpl.getCode());
        vo.setVersion(tpl.getVersion());
        vo.setScene(tpl.getScene());
        vo.setTemplateText(tpl.getTemplateText());
        vo.setStrategyGroup(tpl.getStrategyGroup());
        vo.setIsActive(tpl.getIsActive());
        vo.setRemark(tpl.getRemark());
        vo.setCreatedAt(tpl.getCreatedAt());
        return vo;
    }
}
