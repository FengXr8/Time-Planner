package com.timeplanner.plan.chat.llm;

import java.math.BigDecimal;

/**
 * 参与点②：每周投入抽取（只给 amount + unit，换算与范围判定在代码里做）
 * unit：DAY（每天）| WEEK（每周）
 */
public record HoursExtraction(BigDecimal amount, String unit,
                              boolean needClarify, String clarification) {
}
