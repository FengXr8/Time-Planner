package com.timeplanner.plan.dispatch;

import com.timeplanner.entity.DailyTask;
import org.apache.ibatis.annotations.Insert;

/**
 * daily_task 幂等写入（模块 E）
 *
 * uk_plan_task_date(plan_task_id, task_date) 是唯一键：
 * 命中已存在行时只做空更新，不修改任何业务字段；其他异常照常抛出。
 */
public interface DailyTaskUpsertMapper {

    @Insert("""
            INSERT INTO daily_task
                (user_id, task_date, title, source, plan_task_id, est_minutes, priority, status, sort_order)
            VALUES
                (#{userId}, #{taskDate}, #{title}, 'PLAN', #{planTaskId}, #{estMinutes}, #{priority}, 'TODO', #{sortOrder})
            ON DUPLICATE KEY UPDATE updated_at = updated_at
            """)
    int upsertPlanTask(DailyTask task);
}
