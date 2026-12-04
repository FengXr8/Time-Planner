package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.dto.PlanScheduleVO;
import com.timeplanner.plan.entity.PlanTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface PlanTaskMapper extends BaseMapper<PlanTask> {

    /** Replan：旧版本保留作为历史快照，仅将当前有效行标记归档。 */
    @Update("UPDATE plan_task SET status = 'ARCHIVED' " +
            "WHERE plan_id = #{planId} AND version = #{version} AND status <> 'ARCHIVED'")
    int archiveVersion(@Param("planId") Long planId, @Param("version") Integer version);

    /** Replan：显式列出插入列，避免将旧状态/日期从实体意外复制。 */
    @Insert("INSERT INTO plan_task " +
            "(plan_id, phase_id, version, subject, title, est_minutes, priority, dispensed_date, status) " +
            "VALUES (#{planId}, #{phaseId}, #{version}, #{subject}, #{title}, #{estMinutes}, " +
            "#{priority}, #{dispensedDate}, #{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertReplanTask(PlanTask task);

    /** 手动清单计划打卡/撤销：显式写 completed_at，保证撤销时能把列置 NULL（updateById 会跳过 null） */
    @Update("UPDATE plan_task SET status = #{status}, completed_at = #{completedAt} WHERE id = #{id}")
    int updateManualCheckin(@Param("id") Long id,
                            @Param("status") String status,
                            @Param("completedAt") java.time.LocalDateTime completedAt);

    /** 打卡回流：仅活动投影可回写（已 ARCHIVED 的历史版本任务禁止改回活动状态） */
    @Update("UPDATE plan_task SET status = #{status} WHERE id = #{id} AND status IN ('DISPENSED','DONE')")
    int updateStatusByDailyTask(@Param("id") Long id, @Param("status") String status);

    /** 暂停回退：仅 DISPENSED 的任务回 PENDING 并清空下发日期；已 DONE 的不动 */
    @Update("UPDATE plan_task SET status = 'PENDING', dispensed_date = NULL WHERE id = #{id} AND status = 'DISPENSED'")
    int resetToPending(@Param("id") Long id);

    /** 重新排期：当前版本所有延期任务回 PENDING，交给重排重新装填 */
    @Update("""
            UPDATE plan_task
               SET status = 'PENDING', dispensed_date = NULL
             WHERE plan_id = #{planId} AND version = #{version} AND status = 'DELAYED'
            """)
    int resetDelayedToPending(@Param("planId") Long planId, @Param("version") Integer version);

    /**
     * 执行情况排期明细：当前版本全量任务（含延期/待排）。
     * 手写 SQL 不走 @TableLogic，按 status 排除 ARCHIVED 历史版本行（表无 deleted 列）。
     */
    @Select("""
            SELECT p.id AS planTaskId, p.title, p.subject,
                   p.completion_criteria AS completionCriteria,
                   p.est_minutes AS estMinutes, p.priority, p.status,
                   p.dispensed_date AS dispensedDate,
                   p.priority * 100 + COALESCE(ph.seq, 0) * 10 AS sortOrder
            FROM plan_task p
            LEFT JOIN plan_phase ph ON ph.id = p.phase_id
            WHERE p.plan_id = #{planId}
              AND p.version = #{version}
              AND p.status != 'ARCHIVED'
            ORDER BY p.dispensed_date, sortOrder
            """)
    List<PlanScheduleVO.TaskItem> selectScheduleTasks(@Param("planId") Long planId,
                                                      @Param("version") Integer version);
}
