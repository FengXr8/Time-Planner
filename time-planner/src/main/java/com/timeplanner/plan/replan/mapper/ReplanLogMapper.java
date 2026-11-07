package com.timeplanner.plan.replan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.timeplanner.plan.replan.entity.ReplanLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 重排留档读写（模块 E 滚动重排）
 * selectByPlanIdRequestId 供 R3 confirm 幂等用；selectTimelineByPlanId 供 versions 时间线。
 */
public interface ReplanLogMapper extends BaseMapper<ReplanLog> {

    /** 幂等查：相同 (planId, requestId) 已提交则命中，confirm 返回已提交结果 */
    @Select("SELECT * FROM replan_log WHERE plan_id = #{planId} AND request_id = #{requestId}")
    @Results(id = "replanLogMap", value = {
            // 自定义 SELECT 不继承实体 autoResultMap，JSON 列需显式指定类型处理器
            @Result(column = "cut_task_ids", property = "cutTaskIds", typeHandler = JacksonTypeHandler.class)
    })
    ReplanLog selectByPlanIdRequestId(@Param("planId") Long planId, @Param("requestId") String requestId);

    /** 版本时间线（versions 接口用，按时间升序） */
    @Select("SELECT * FROM replan_log WHERE plan_id = #{planId} ORDER BY created_at ASC")
    List<ReplanLog> selectTimelineByPlanId(@Param("planId") Long planId);
}
