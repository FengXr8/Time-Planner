package com.timeplanner.plan.generator;

import com.timeplanner.plan.dto.PlanContext;
import com.timeplanner.plan.dto.suggestion.PlanSuggestion;

/**
 * 计划生成器统一接口：LLM 与规则双实现，可拔插
 * 输入脱敏后的目标上下文，输出意图层计划（不含日期、不含用户信息）
 */
public interface PlanGenerator {

    PlanSuggestion generate(PlanContext ctx);

    /** 实际生成者标记：LLM / RULE（落库留痕用） */
    String name();
}
