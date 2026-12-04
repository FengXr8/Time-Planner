package com.timeplanner.plan.mapper;

import com.timeplanner.entity.DailyTask;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 手动清单计划的打卡投影（daily_task）读写。
 *
 * 口径：手动清单计划不预先下发，只有打卡时才按需生成一条已完成投影；
 * 本系统的按日完成率与热力日历只认 daily_task（CheckinStatService.computeDayStat
 * 统计 daily_task WHERE user_id=? AND task_date=?），因此投影是唯一事实来源。
 *
 * 【唯一键坑】uk_plan_task_date(plan_task_id, task_date) 不含 deleted 列：
 * 撤销打卡只做逻辑删（deleted=1），同日重新打卡会命中旧行；
 * 纯 INSERT 会因唯一键冲突静默失败，必须用 ON DUPLICATE KEY UPDATE 复活。
 */
public interface ManualPlanProjectionMapper {

    /** 打卡投影 upsert：命中逻辑删过的旧行时复活并刷新内容 */
    @Insert("""
            INSERT INTO daily_task
              (user_id, task_date, title, source, plan_task_id, est_minutes, priority,
               status, completed_at, sort_order, deleted)
            VALUES
              (#{userId}, #{taskDate}, #{title}, 'MANUAL_PLAN', #{planTaskId}, #{estMinutes},
               #{priority}, 'DONE', #{completedAt}, #{sortOrder}, 0)
            ON DUPLICATE KEY UPDATE
              deleted=0, status='DONE', completed_at=VALUES(completed_at),
              title=VALUES(title), est_minutes=VALUES(est_minutes), updated_at=NOW()
            """)
    int upsert(@Param("userId") Long userId,
               @Param("taskDate") LocalDate taskDate,
               @Param("title") String title,
               @Param("planTaskId") Long planTaskId,
               @Param("estMinutes") Integer estMinutes,
               @Param("priority") Integer priority,
               @Param("completedAt") LocalDateTime completedAt,
               @Param("sortOrder") Integer sortOrder);

    /** 某任务当前未删投影（一个任务最多一条；自定义 SQL 不经过 @TableLogic，需显式过滤） */
    @Select("SELECT id, task_date, status FROM daily_task " +
            "WHERE plan_task_id = #{planTaskId} AND deleted = 0 ORDER BY id DESC LIMIT 1")
    DailyTask selectActiveByPlanTaskId(@Param("planTaskId") Long planTaskId);

    /** 逻辑删某任务的全部未删投影（撤销打卡 / 改补记日期前先移除旧投影） */
    @Update("UPDATE daily_task SET deleted = 1, updated_at = NOW() " +
            "WHERE plan_task_id = #{planTaskId} AND deleted = 0")
    int logicalDeleteByPlanTaskId(@Param("planTaskId") Long planTaskId);

    /** 已打卡任务改名 / 改时长后同步投影，保持每日清单与计划详情一致 */
    @Update("UPDATE daily_task SET title = #{title}, est_minutes = #{estMinutes}, updated_at = NOW() " +
            "WHERE plan_task_id = #{planTaskId} AND deleted = 0")
    int syncProjection(@Param("planTaskId") Long planTaskId,
                       @Param("title") String title,
                       @Param("estMinutes") Integer estMinutes);
}
