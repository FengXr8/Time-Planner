package com.timeplanner.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.entity.TimeBlock;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface TimeBlockMapper extends BaseMapper<TimeBlock> {

    /** 用户全历史时间块时长合计（分钟），单条 SUM 聚合，避免全量拉取明细 */
    @Select("""
            SELECT COALESCE(SUM(duration_minutes), 0)
            FROM time_block
            WHERE user_id = #{userId} AND deleted = 0
            """)
    Integer selectTotalMinutes(@Param("userId") Long userId);
}
