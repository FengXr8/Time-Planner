package com.timeplanner.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.mapper.PromptTemplateMapper;
import org.springframework.stereotype.Service;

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
}
