package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.entity.PlanTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface PlanTaskMapper extends BaseMapper<PlanTask> {

    /** 打卡回流：daily_task 状态变更同步到对应 plan_task（DONE→DONE，其余→DISPENSED） */
    @Update("UPDATE plan_task SET status = #{status} WHERE id = #{id}")
    int updateStatusByDailyTask(@Param("id") Long id, @Param("status") String status);

    /** 暂停回退：仅 DISPENSED 的新知任务回 PENDING 并清空下发日期；复习与已 DONE 的不动 */
    @Update("UPDATE plan_task SET status = 'PENDING', dispensed_date = NULL WHERE id = #{id} AND status = 'DISPENSED' AND is_review = 0")
    int resetToPending(@Param("id") Long id);

    /**
     * 重新排期：当前版本所有延期的新知任务回 PENDING，交给重排重新装填。
     * 复习任务不会被置延期（ReviewGenerator 直接丢弃越界轮次），显式排除以保持语义一致。
     */
    @Update("""
            UPDATE plan_task
               SET status = 'PENDING', dispensed_date = NULL
             WHERE plan_id = #{planId} AND version = #{version} AND status = 'DELAYED' AND is_review = 0
            """)
    int resetDelayedToPending(@Param("planId") Long planId, @Param("version") Integer version);
}
