package com.timeplanner.plan.dispatch;

import com.timeplanner.plan.entity.StudyPlan;

import java.time.LocalDate;

/**
 * 每日学习容量提供者（模块 E 容量模型扩展点）
 *
 * 多个实现按 @Order 升序组成兜底链，取第一个返回 >0 的结果。
 * 返回 <=0 表示本 Provider 无法给出结论，交给链上下一个。
 */
public interface CapacityProvider {

    /** 某日的学习容量（分钟） */
    int capOf(Long userId, StudyPlan plan, LocalDate date);
}
