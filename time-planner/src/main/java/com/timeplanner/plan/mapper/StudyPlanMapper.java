package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.entity.StudyPlan;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface StudyPlanMapper extends BaseMapper<StudyPlan> {

    /**
     * 确认下发前加行锁（模块 E 幂等第二层）
     * 自定义 SQL 不经过 @TableLogic，需显式过滤 deleted=0
     */
    @Select("SELECT * FROM study_plan WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    StudyPlan selectByIdForUpdate(@Param("id") Long id);

    /** Replan：持有主表行锁时仍做版本条件更新，作为最后一道 CAS 守卫。 */
    @Update("UPDATE study_plan SET current_version = #{newVersion}, updated_at = NOW() " +
            "WHERE id = #{id} AND current_version = #{expectedVersion} AND status = 'CONFIRMED' AND deleted = 0")
    int advanceVersion(@Param("id") Long id,
                       @Param("expectedVersion") Integer expectedVersion,
                       @Param("newVersion") Integer newVersion);

    /**
     * 删除未下发计划：仅当状态属于 DRAFT/GENERATING/FAILED 且未被删除时才置 deleted=1。
     * 自定义 SQL 不走 @TableLogic 自动过滤，需显式带 deleted=0；返回受影响行数供上层判断是否命中。
     * 状态条件作为 CAS 守卫，避免"校验时可删、执行时状态已变"的竞态。
     */
    @Update("UPDATE study_plan SET deleted = 1, updated_at = NOW() " +
            "WHERE id = #{id} AND status IN ('DRAFT','GENERATING','FAILED') AND deleted = 0")
    int deleteIfNotDispatched(@Param("id") Long id);

    /**
     * 生成链路终态推进：仅当状态仍为 GENERATING、未删除且 generation_attempt 未被新一轮重试
     * 递增时才置 DRAFT。attempt 作为栅栏，保证旧任务晚到不会覆盖新任务结果。
     */
    @Update("UPDATE study_plan SET status = 'DRAFT', generator = #{generator}, updated_at = NOW() " +
            "WHERE id = #{id} AND status = 'GENERATING' AND deleted = 0 AND generation_attempt = #{attempt}")
    int markDraftIfGeneratingAndAttempt(@Param("id") Long id,
                                        @Param("generator") String generator,
                                        @Param("attempt") Integer attempt);

    /**
     * 失败终态推进：同样带状态条件，避免超时任务/旧任务把已完成的 DRAFT 覆写为 FAILED。
     */
    @Update("UPDATE study_plan SET status = 'FAILED', updated_at = NOW() " +
            "WHERE id = #{id} AND status = 'GENERATING' AND deleted = 0")
    int markFailedIfGenerating(@Param("id") Long id);
}
