package com.timeplanner.plan.dispatch;

import com.timeplanner.entity.DailyTask;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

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

    /** 暂停：查询某计划指定日期起的计划投影（绕过 @TableLogic，只看未删除行） */
    @Select("""
            SELECT d.id, d.user_id, d.task_date, d.plan_task_id, d.status
            FROM daily_task d
            JOIN plan_task p ON p.id = d.plan_task_id
            WHERE p.plan_id = #{planId} AND d.task_date >= #{fromDate} AND d.deleted = 0
            """)
    List<DailyTask> selectPlanProjectionsFrom(@Param("planId") Long planId,
                                              @Param("fromDate") LocalDate fromDate);

    /** 暂停：逻辑删除投影（专用方法名，区别于用户主动删除） */
    @Update("UPDATE daily_task SET deleted = 1, updated_at = NOW() WHERE id = #{id}")
    int logicalDeleteById(@Param("id") Long id);

    /**
     * 恢复：显式复活已逻辑删除的投影。
     * 唯一键不含 deleted 列，只靠 upsert 会命中 deleted=1 的行而静默失败。
     */
    @Update("""
            UPDATE daily_task
               SET deleted = 0, status = 'TODO', completed_at = NULL, updated_at = NOW()
             WHERE plan_task_id = #{planTaskId} AND task_date = #{taskDate} AND deleted = 1
            """)
    int revive(@Param("planTaskId") Long planTaskId, @Param("taskDate") LocalDate taskDate);

    /**
     * 恢复：复活复习任务的投影。
     * 复习任务在暂停时不回 PENDING（否则恢复时会被当成新知重排并挤占容量），
     * 因此按「已 DISPENSED 的 is_review=1 任务」批量复活，日期保持原样。
     */
    @Update("""
            UPDATE daily_task d
              JOIN plan_task p ON p.id = d.plan_task_id
               SET d.deleted = 0, d.status = 'TODO', d.completed_at = NULL, d.updated_at = NOW()
             WHERE p.plan_id = #{planId} AND d.deleted = 1 AND p.status = 'DISPENSED' AND p.is_review = 1
            """)
    int reviveReviewProjections(@Param("planId") Long planId);
}
