package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.entity.PlanPhase;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface PlanPhaseMapper extends BaseMapper<PlanPhase> {

    @Select("SELECT * FROM plan_phase WHERE plan_id = #{planId} AND version = #{version} ORDER BY seq ASC")
    List<PlanPhase> selectVersion(@Param("planId") Long planId, @Param("version") Integer version);

    @Insert("INSERT INTO plan_phase (plan_id, version, seq, name, goal) " +
            "VALUES (#{planId}, #{version}, #{seq}, #{name}, #{goal})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertPhase(PlanPhase phase);
}
