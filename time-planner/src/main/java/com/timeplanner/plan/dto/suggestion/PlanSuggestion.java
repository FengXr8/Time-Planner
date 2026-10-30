package com.timeplanner.plan.dto.suggestion;

import java.util.List;

/**
 * LLM/规则生成器输出的唯一形状：意图层计划（无日期、无用户信息）
 */
public record PlanSuggestion(String planName, List<PhaseSuggestion> phases) {
}
