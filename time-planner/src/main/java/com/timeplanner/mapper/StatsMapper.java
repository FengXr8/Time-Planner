package com.timeplanner.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 模块 F 统计聚合查询（投入口径）
 * 全部走聚合 SQL，禁止把明细拉到内存再算；区间均为闭区间 [start, end]。
 */
public interface StatsMapper {

    /** 按分类聚合投入分钟（分类已删归并为 NULL，由 service 填"已删除分类"） */
    @Select("""
            SELECT c.id AS categoryId,
                   COALESCE(c.name, '已删除分类') AS categoryName,
                   COALESCE(c.color, '#BFBFBF') AS categoryColor,
                   SUM(tb.duration_minutes) AS minutes
            FROM time_block tb
            LEFT JOIN category c ON c.id = tb.category_id
            WHERE tb.user_id = #{userId} AND tb.deleted = 0
              AND tb.block_date BETWEEN #{start} AND #{end}
            GROUP BY c.id, c.name, c.color
            ORDER BY minutes DESC
            """)
    List<CategoryRow> selectMinutesByCategory(@Param("userId") Long userId,
                                              @Param("start") LocalDate start,
                                              @Param("end") LocalDate end);

    /** 按日聚合投入分钟与记录条数 */
    @Select("""
            SELECT tb.block_date AS date,
                   SUM(tb.duration_minutes) AS minutes,
                   COUNT(*) AS blockCount
            FROM time_block tb
            WHERE tb.user_id = #{userId} AND tb.deleted = 0
              AND tb.block_date BETWEEN #{start} AND #{end}
            GROUP BY tb.block_date
            ORDER BY tb.block_date
            """)
    List<DailyRow> selectMinutesByDate(@Param("userId") Long userId,
                                       @Param("start") LocalDate start,
                                       @Param("end") LocalDate end);

    /** 区间内打卡完成率快照（直接读 checkin_stat 历史结算值） */
    @Select("""
            SELECT cs.stat_date AS date, cs.total_count AS total, cs.done_count AS done,
                   cs.skipped_count AS skipped, cs.completion_rate AS completionRate,
                   cs.success AS success, cs.streak AS streak
            FROM checkin_stat cs
            WHERE cs.user_id = #{userId} AND cs.stat_date BETWEEN #{start} AND #{end}
            ORDER BY cs.stat_date
            """)
    List<CompletionRow> selectCompletionByDate(@Param("userId") Long userId,
                                               @Param("start") LocalDate start,
                                               @Param("end") LocalDate end);

    /** 区间内最大连续成功天数 */
    @Select("""
            SELECT COALESCE(MAX(cs.streak), 0)
            FROM checkin_stat cs
            WHERE cs.user_id = #{userId} AND cs.stat_date BETWEEN #{start} AND #{end}
            """)
    int selectMaxStreak(@Param("userId") Long userId,
                        @Param("start") LocalDate start,
                        @Param("end") LocalDate end);

    /**
     * 计划 vs 实际：
     *  planned = 当前版本全部 plan_task.est_minutes 之和
     *  actual  = 通过 daily_task.plan_task_id 关联到 plan_task 后，
     *            补记 time_block（source 形如 task:{dailyTaskId}）的时长之和
     *  用派生表先按 plan 聚合 actual，避免 JOIN 放大 est_minutes。
     */
    @Select("""
            SELECT sp.id AS planId, sp.title AS planTitle,
                   SUM(pt.est_minutes) AS plannedMinutes,
                   COALESCE(act.actualMinutes, 0) AS actualMinutes
            FROM study_plan sp
            JOIN plan_task pt ON pt.plan_id = sp.id AND pt.version = sp.current_version
            LEFT JOIN (
                SELECT pt3.plan_id AS planId, SUM(tb.duration_minutes) AS actualMinutes
                FROM plan_task pt3
                JOIN daily_task d3 ON d3.plan_task_id = pt3.id AND d3.deleted = 0
                JOIN time_block tb ON tb.deleted = 0 AND tb.source = CONCAT('task:', d3.id)
                GROUP BY pt3.plan_id
            ) act ON act.planId = sp.id
            WHERE sp.user_id = #{userId} AND sp.deleted = 0 AND sp.status = 'CONFIRMED'
            GROUP BY sp.id, sp.title, act.actualMinutes
            ORDER BY actualMinutes DESC
            """)
    List<PlanActualRow> selectPlanActual(@Param("userId") Long userId);

    /** CSV 导出明细 */
    @Select("""
            SELECT tb.block_date AS blockDate,
                   COALESCE(c.name, '已删除分类') AS category,
                   tb.start_time AS startTime,
                   tb.end_time AS endTime,
                   tb.duration_minutes AS durationMinutes,
                   tb.source AS source,
                   tb.note AS note
            FROM time_block tb
            LEFT JOIN category c ON c.id = tb.category_id
            WHERE tb.user_id = #{userId} AND tb.deleted = 0
              AND tb.block_date BETWEEN #{start} AND #{end}
            ORDER BY tb.block_date, tb.start_time
            """)
    List<CsvRow> selectExportRows(@Param("userId") Long userId,
                                  @Param("start") LocalDate start,
                                  @Param("end") LocalDate end);

    class CategoryRow {
        private Long categoryId;
        private String categoryName;
        private String categoryColor;
        private Integer minutes;
        public Long getCategoryId() { return categoryId; }
        public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
        public String getCategoryName() { return categoryName; }
        public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
        public String getCategoryColor() { return categoryColor; }
        public void setCategoryColor(String categoryColor) { this.categoryColor = categoryColor; }
        public Integer getMinutes() { return minutes; }
        public void setMinutes(Integer minutes) { this.minutes = minutes; }
    }

    class DailyRow {
        private LocalDate date;
        private Integer minutes;
        private Integer blockCount;
        public LocalDate getDate() { return date; }
        public void setDate(LocalDate date) { this.date = date; }
        public Integer getMinutes() { return minutes; }
        public void setMinutes(Integer minutes) { this.minutes = minutes; }
        public Integer getBlockCount() { return blockCount; }
        public void setBlockCount(Integer blockCount) { this.blockCount = blockCount; }
    }

    class CompletionRow {
        private LocalDate date;
        private Integer total;
        private Integer done;
        private Integer skipped;
        private BigDecimal completionRate;
        private Integer success;
        private Integer streak;
        public LocalDate getDate() { return date; }
        public void setDate(LocalDate date) { this.date = date; }
        public Integer getTotal() { return total; }
        public void setTotal(Integer total) { this.total = total; }
        public Integer getDone() { return done; }
        public void setDone(Integer done) { this.done = done; }
        public Integer getSkipped() { return skipped; }
        public void setSkipped(Integer skipped) { this.skipped = skipped; }
        public BigDecimal getCompletionRate() { return completionRate; }
        public void setCompletionRate(BigDecimal completionRate) { this.completionRate = completionRate; }
        public Integer getSuccess() { return success; }
        public void setSuccess(Integer success) { this.success = success; }
        public Integer getStreak() { return streak; }
        public void setStreak(Integer streak) { this.streak = streak; }
    }

    class PlanActualRow {
        private Long planId;
        private String planTitle;
        private Integer plannedMinutes;
        private Integer actualMinutes;
        public Long getPlanId() { return planId; }
        public void setPlanId(Long planId) { this.planId = planId; }
        public String getPlanTitle() { return planTitle; }
        public void setPlanTitle(String planTitle) { this.planTitle = planTitle; }
        public Integer getPlannedMinutes() { return plannedMinutes; }
        public void setPlannedMinutes(Integer plannedMinutes) { this.plannedMinutes = plannedMinutes; }
        public Integer getActualMinutes() { return actualMinutes; }
        public void setActualMinutes(Integer actualMinutes) { this.actualMinutes = actualMinutes; }
    }

    class CsvRow {
        private LocalDate blockDate;
        private String category;
        private String startTime;
        private String endTime;
        private Integer durationMinutes;
        private String source;
        private String note;
        public LocalDate getBlockDate() { return blockDate; }
        public void setBlockDate(LocalDate blockDate) { this.blockDate = blockDate; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public String getStartTime() { return startTime; }
        public void setStartTime(String startTime) { this.startTime = startTime; }
        public String getEndTime() { return endTime; }
        public void setEndTime(String endTime) { this.endTime = endTime; }
        public Integer getDurationMinutes() { return durationMinutes; }
        public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
    }
}
