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
     * 因此按「已 DISPENSED 的 is_review=1 任务」批量复活。
     * 暂停跨天后原日期可能已是过去：统一顺延到今天，并同步 plan_task.dispensed_date，
     * 避免旧日期冒出 TODO、也避免打卡统计与计划任务日期脱节。
     * 只处理当前版本：replan 后旧版本复习不应被复活。
     */
    @Update("""
            UPDATE daily_task d
              JOIN plan_task p ON p.id = d.plan_task_id
              JOIN study_plan sp ON sp.id = p.plan_id
               SET d.deleted = 0,
                   d.task_date = GREATEST(d.task_date, #{today}),
                   d.status = 'TODO',
                   d.completed_at = NULL,
                   d.updated_at = NOW(),
                   p.dispensed_date = GREATEST(p.dispensed_date, #{today})
             WHERE p.plan_id = #{planId} AND p.version = sp.current_version
               AND d.deleted = 1 AND p.status = 'DISPENSED' AND p.is_review = 1
            """)
    int reviveReviewProjections(@Param("planId") Long planId, @Param("today") LocalDate today);

    /**
     * 恢复前：本次将被复活的复习任务 id（用于复活后的日期校正，避免误改从未删除的复习）。
     * 条件与 reviveReviewProjections 保持一致。
     */
    @Select("""
            SELECT DISTINCT p.id
            FROM daily_task d
            JOIN plan_task p ON p.id = d.plan_task_id
            JOIN study_plan sp ON sp.id = p.plan_id
            WHERE p.plan_id = #{planId} AND p.version = sp.current_version
              AND d.deleted = 1 AND p.status = 'DISPENSED' AND p.is_review = 1
            """)
    List<Long> selectRevivableReviewTaskIds(@Param("planId") Long planId);

    /**
     * 复习日期校正：把某计划任务的未删除投影挪到新日期（复习必须晚于源任务）。
     * 一个 plan_task 只有一条投影，因此按 plan_task_id 整体更新即可。
     */
    @Update("""
            UPDATE daily_task
               SET task_date = #{taskDate}, updated_at = NOW()
             WHERE plan_task_id = #{planTaskId} AND deleted = 0
            """)
    int moveProjection(@Param("planTaskId") Long planTaskId, @Param("taskDate") LocalDate taskDate);

    /** 复习轮次越过截止日：整轮裁掉，删除该计划任务的全部未删除投影 */
    @Update("""
            UPDATE daily_task
               SET deleted = 1, updated_at = NOW()
             WHERE plan_task_id = #{planTaskId} AND deleted = 0
            """)
    int logicalDeleteByPlanTaskId(@Param("planTaskId") Long planTaskId);

    /**
     * 恢复/重排前统计已占用容量：当前版本在 fromDate 之后未删除投影的日分钟合计。
     * MyBatis 注解 SQL 不能直接映射 Map<LocalDate,Integer>，返回行记录由 service 转 Map。
     */
    @Select("""
            SELECT d.task_date AS date, SUM(d.est_minutes) AS minutes
            FROM daily_task d
            JOIN plan_task p ON p.id = d.plan_task_id
            WHERE p.plan_id = #{planId} AND p.version = #{version}
              AND d.deleted = 0 AND d.task_date >= #{fromDate}
            GROUP BY d.task_date
            """)
    List<DayUsageRow> selectActiveUsage(@Param("planId") Long planId,
                                        @Param("version") Integer version,
                                        @Param("fromDate") LocalDate fromDate);

    /** 日占用行记录（MyBatis 按 setter 映射，不用 record 避免依赖构造参数名） */
    class DayUsageRow {
        private LocalDate date;
        private int minutes;

        public LocalDate getDate() { return date; }
        public void setDate(LocalDate date) { this.date = date; }
        public int getMinutes() { return minutes; }
        public void setMinutes(int minutes) { this.minutes = minutes; }
    }

    /**
     * 00:30 补发：查询「今天应发但清单里缺失」的计划任务。
     * 只补当天（dispensed_date = date）；PAUSED/COMPLETED 计划不补；历史漏发不追补。
     * sort_order 直接按 priority × 100 + 阶段序号 × 10 计算，免去额外查阶段表。
     */
    @Select("""
            SELECT p.id AS plan_task_id,
                   sp.user_id AS user_id,
                   p.dispensed_date AS task_date,
                   p.title AS title,
                   p.est_minutes AS est_minutes,
                   p.priority AS priority,
                   p.priority * 100 + COALESCE(ph.seq, 0) * 10 AS sort_order
            FROM plan_task p
            JOIN study_plan sp ON sp.id = p.plan_id
            LEFT JOIN plan_phase ph ON ph.id = p.phase_id
            WHERE sp.status = 'CONFIRMED' AND sp.deleted = 0
              AND p.version = sp.current_version
              AND p.status = 'DISPENSED'
              AND p.dispensed_date = #{date}
              AND NOT EXISTS (
                  SELECT 1 FROM daily_task d
                  WHERE d.plan_task_id = p.id AND d.task_date = p.dispensed_date AND d.deleted = 0
              )
            """)
    List<DailyTask> selectMissingProjections(@Param("date") LocalDate date);
}
