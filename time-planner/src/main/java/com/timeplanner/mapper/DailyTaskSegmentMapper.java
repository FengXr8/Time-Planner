package com.timeplanner.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.entity.DailyTaskSegment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 每日任务分段 Mapper。
 * 包路径在 @MapperScan("com.timeplanner.mapper") 覆盖范围内，
 * 无需改 TimePlannerApplication。
 *
 * 注意：本表不做逻辑删除（无 deleted 列、实体不加 @TableLogic），
 * 调整/取消拆分、删除主任务时用 MP delete(...) 物理删除分段行。
 */
@Mapper
public interface DailyTaskSegmentMapper extends BaseMapper<DailyTaskSegment> {
}
