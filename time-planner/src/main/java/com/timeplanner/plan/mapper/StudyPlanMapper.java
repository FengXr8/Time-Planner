package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.entity.StudyPlan;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface StudyPlanMapper extends BaseMapper<StudyPlan> {

    /**
     * 确认下发前加行锁（模块 E 幂等第二层）
     * 自定义 SQL 不经过 @TableLogic，需显式过滤 deleted=0
     */
    @Select("SELECT * FROM study_plan WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    StudyPlan selectByIdForUpdate(@Param("id") Long id);
}
