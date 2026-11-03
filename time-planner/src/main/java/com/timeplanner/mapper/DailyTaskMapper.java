package com.timeplanner.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.dto.DailyTaskVO;
import com.timeplanner.entity.DailyTask;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

public interface DailyTaskMapper extends BaseMapper<DailyTask> {

    String JOIN_COLUMNS = """
            d.id, d.task_date, d.title, d.source, d.plan_task_id, d.est_minutes,
            d.priority, d.status, d.completed_at, d.sort_order,
            p.plan_id, s.title AS plan_title, ph.name AS phase_name,
            p.is_review, p.review_round, s.status AS plan_status, s.deadline AS plan_deadline
            """;

    String JOIN_TABLES = """
            FROM daily_task d
            LEFT JOIN plan_task  p  ON p.id  = d.plan_task_id
            LEFT JOIN study_plan s  ON s.id  = p.plan_id
            LEFT JOIN plan_phase ph ON ph.id = p.phase_id
            """;

    /** 按日期查询（含来源计划信息），每日清单卡片化用 */
    @Select("SELECT " + JOIN_COLUMNS + JOIN_TABLES + """
            WHERE d.user_id = #{userId} AND d.deleted = 0 AND d.task_date = #{date}
            ORDER BY d.sort_order, d.id
            """)
    List<DailyTaskVO> listByDate(@Param("userId") Long userId, @Param("date") LocalDate date);

    /** 按日期区间查询（含来源计划信息），打卡月历页用 */
    @Select("SELECT " + JOIN_COLUMNS + JOIN_TABLES + """
            WHERE d.user_id = #{userId} AND d.deleted = 0
              AND d.task_date BETWEEN #{from} AND #{to}
            ORDER BY d.task_date, d.sort_order, d.id
            """)
    List<DailyTaskVO> listByRange(@Param("userId") Long userId,
                                  @Param("from") LocalDate from,
                                  @Param("to") LocalDate to);
}
