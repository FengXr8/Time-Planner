package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.timeplanner.admin.dto.PromptTemplateCreateRequest;
import com.timeplanner.admin.dto.PromptTemplateUpdateRequest;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.mapper.PromptTemplateMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 提示词模板服务：模板永不硬编码，业务调用取 is_active=1 的最新版
 */
@Service
public class PromptTemplateService {

    private final PromptTemplateMapper templateMapper;

    public PromptTemplateService(PromptTemplateMapper templateMapper) {
        this.templateMapper = templateMapper;
    }

    /** 加载场景当前生效模板（EXAM→EXAM_PLAN，SKILL→SKILL_PLAN，REPLAN→REPLAN） */
    public PromptTemplate loadActive(String scene) {
        String code = "REPLAN".equals(scene) ? PromptTemplate.CODE_REPLAN : scene + "_PLAN";
        return templateMapper.selectOne(new QueryWrapper<PromptTemplate>()
                .eq("code", code).eq("is_active", 1)
                .orderByDesc("version").last("LIMIT 1"));
    }

    /** 占位符渲染：{key} ← vars[key]（缺失键保留原样，便于排错） */
    public String render(String template, Map<String, Object> vars) {
        String result = template;
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            result = result.replace("{" + e.getKey() + "}", String.valueOf(e.getValue()));
        }
        return result;
    }

    // ---------- 管理员管理方法（模块 G） ----------

    /** 列出全部模板（按 code + version 排序） */
    public List<PromptTemplate> listAll() {
        return templateMapper.selectList(new QueryWrapper<PromptTemplate>()
                .orderByAsc("code").orderByDesc("version"));
    }

    /** 按 ID 获取模板 */
    public PromptTemplate getById(Long id) {
        return templateMapper.selectById(id);
    }

    /**
     * 新建版本：同 code 下 version 自动 +1，新建版本默认 inactive。
     * 若该 code 尚无任何版本，则 version=1 且自动激活。
     */
    @Transactional
    public PromptTemplate createVersion(PromptTemplateCreateRequest req) {
        Integer maxVersion = templateMapper.selectList(new QueryWrapper<PromptTemplate>()
                        .eq("code", req.getCode()))
                .stream().map(PromptTemplate::getVersion)
                .max(Integer::compareTo).orElse(0);
        PromptTemplate tpl = new PromptTemplate();
        tpl.setCode(req.getCode());
        tpl.setVersion(maxVersion + 1);
        tpl.setScene(req.getScene());
        tpl.setTemplateText(req.getTemplateText());
        tpl.setStrategyGroup(req.getStrategyGroup());
        tpl.setIsActive(maxVersion == 0 ? 1 : 0);
        tpl.setRemark(req.getRemark());
        templateMapper.insert(tpl);
        return tpl;
    }

    /** 编辑模板正文与备注（不改 version/code/scene/is_active） */
    @Transactional
    public void update(Long id, PromptTemplateUpdateRequest req) {
        PromptTemplate tpl = new PromptTemplate();
        tpl.setId(id);
        tpl.setTemplateText(req.getTemplateText());
        tpl.setRemark(req.getRemark());
        templateMapper.updateById(tpl);
    }

    /**
     * 激活指定版本：同 code 下其他版本全部置为 inactive，本版本置为 active。
     * 保证同一 code 下只有一个 is_active=1 的版本。
     */
    @Transactional
    public void activate(Long id) {
        PromptTemplate target = templateMapper.selectById(id);
        if (target == null) {
            throw new IllegalArgumentException("模板不存在: " + id);
        }
        templateMapper.update(null, new UpdateWrapper<PromptTemplate>()
                .eq("code", target.getCode())
                .set("is_active", 0));
        templateMapper.update(null, new UpdateWrapper<PromptTemplate>()
                .eq("id", id)
                .set("is_active", 1));
    }
}
