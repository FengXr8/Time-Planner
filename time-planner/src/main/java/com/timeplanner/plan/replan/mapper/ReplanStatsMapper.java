package com.timeplanner.plan.replan.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 重排统计查询（模块 E 滚动重排，14 天窗口）
 * 只放必须 JOIN 的聚合 SQL（实际学习分钟要 JOIN category.is_study）；
 * plan_task 窗口统计由 ReplanService 用 BaseMapper QueryWrapper + 内存计算，可控性更好。
 */
public interface ReplanStatsMapper {

    /**
     * 窗口内实际学习分钟（按日聚合）：
     * time_block.deleted=0 且所属 category.is_study=1 的 duration_minutes 合计，按 block_date 分组。
     * service 层据此算 actualDailyMinutes（总/记录天数）与 recordDays（有记录的自然日数）。
     */
    @Select("""
            SELECT tb.block_date AS date, SUM(tb.duration_minutes) AS minutes
            FROM time_block tb
            JOIN category c ON c.id = tb.category_id
            WHERE tb.user_id = #{userId} AND tb.deleted = 0 AND c.is_study = 1
              AND tb.block_date BETWEEN #{startDate} AND #{endDate}
            GROUP BY tb.block_date
            """)
    List<DateMinutesRow> selectStudyMinutesByDate(@Param("userId") Long userId,
                                                  @Param("startDate") LocalDate startDate,
                                                  @Param("endDate") LocalDate endDate);

    /**
     * 查询某计划当前版本下被用户跳过的 plan_task_id 集合（daily_task.status=SKIPPED）。
     * 重排候选集据此排除已跳过项，不在新版本复活（方案 §5）。
     */
    @Select("""
            SELECT d.plan_task_id
            FROM daily_task d
            JOIN plan_task p ON p.id = d.plan_task_id
            WHERE p.plan_id = #{planId} AND p.version = #{version}
              AND d.status = 'SKIPPED' AND d.deleted = 0
            """)
    List<Long> selectSkippedPlanTaskIds(@Param("planId") Long planId,
                                        @Param("version") Integer version);

    /** 日学习分钟行记录（MyBatis 按 setter 映射，不用 record 避免依赖构造参数名） */
    class DateMinutesRow {
        private LocalDate date;
        private int minutes;

        public LocalDate getDate() { return date; }
        public void setDate(LocalDate date) { this.date = date; }
        public int getMinutes() { return minutes; }
        public void setMinutes(int minutes) { this.minutes = minutes; }
    }
}
