package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.entity.PlanTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Update;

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
}
