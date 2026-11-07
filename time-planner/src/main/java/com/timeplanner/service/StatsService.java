package com.timeplanner.service;

import com.timeplanner.dto.*;
import com.timeplanner.mapper.StatsMapper;
import com.timeplanner.mapper.StatsMapper.*;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 模块 F 统计分析服务（投入口径）
 * 口径：
 *  - 投入分钟 = SUM(time_block.duration_minutes)，按 user + 区间过滤
 *  - 完成率 = checkin_stat 历史快照（DONE/总数，SKIPPED 计分母不计分子）
 *  - 计划 vs 实际：planned=当前版本 est_minutes 之和；actual=补记 time_block 之和
 */
@Service
public class StatsService {

    /** 默认区间天数 */
    private static final int DEFAULT_RANGE_DAYS = 30;
    /** 最长区间天数（含首尾） */
    private static final int MAX_RANGE_DAYS = 366;

    private final StatsMapper statsMapper;

    public StatsService(StatsMapper statsMapper) {
        this.statsMapper = statsMapper;
    }

    /** 归一化区间：默认近 30 天，首尾倒置则交换，超长截断到 366 天 */
    public LocalDate[] normalizeRange(LocalDate start, LocalDate end) {
        LocalDate today = LocalDate.now();
        if (start == null || end == null) {
            end = today;
            start = end.minusDays(DEFAULT_RANGE_DAYS - 1L);
        }
        if (start.isAfter(end)) {
            LocalDate tmp = start;
            start = end;
            end = tmp;
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_RANGE_DAYS) {
            end = start.plusDays(MAX_RANGE_DAYS - 1L);
        }
        return new LocalDate[]{start, end};
    }

    public StatsOverviewVO overview(Long userId, LocalDate start, LocalDate end) {
        LocalDate[] r = normalizeRange(start, end);
        start = r[0]; end = r[1];
        List<CategoryRow> cats = statsMapper.selectMinutesByCategory(userId, start, end);
        int total = cats.stream().mapToInt(c -> c.getMinutes() == null ? 0 : c.getMinutes()).sum();
        int recordDays = statsMapper.selectMinutesByDate(userId, start, end).size();
        int rangeDays = (int) (ChronoUnit.DAYS.between(start, end) + 1);
        int maxStreak = statsMapper.selectMaxStreak(userId, start, end);

        StatsOverviewVO vo = new StatsOverviewVO();
        vo.setStart(start);
        vo.setEnd(end);
        vo.setRangeDays(rangeDays);
        vo.setTotalMinutes(total);
        vo.setRecordDays(recordDays);
        vo.setAvgMinutesPerDay(rangeDays == 0 ? 0 : total / rangeDays);
        vo.setMaxStreak(maxStreak);
        return vo;
    }

    public List<StatsCategoryVO> category(Long userId, LocalDate start, LocalDate end) {
        LocalDate[] r = normalizeRange(start, end);
        return statsMapper.selectMinutesByCategory(userId, r[0], r[1]).stream().map(row -> {
            StatsCategoryVO vo = new StatsCategoryVO();
            vo.setCategoryId(row.getCategoryId());
            vo.setCategoryName(row.getCategoryName());
            vo.setCategoryColor(row.getCategoryColor());
            vo.setMinutes(row.getMinutes());
            return vo;
        }).toList();
    }

    public List<StatsDailyTrendVO> daily(Long userId, LocalDate start, LocalDate end) {
        LocalDate[] r = normalizeRange(start, end);
        return statsMapper.selectMinutesByDate(userId, r[0], r[1]).stream().map(row -> {
            StatsDailyTrendVO vo = new StatsDailyTrendVO();
            vo.setDate(row.getDate());
            vo.setMinutes(row.getMinutes());
            vo.setBlockCount(row.getBlockCount());
            return vo;
        }).toList();
    }

    public List<StatsCompletionVO> completion(Long userId, LocalDate start, LocalDate end) {
        LocalDate[] r = normalizeRange(start, end);
        return statsMapper.selectCompletionByDate(userId, r[0], r[1]).stream().map(row -> {
            StatsCompletionVO vo = new StatsCompletionVO();
            vo.setDate(row.getDate());
            vo.setTotal(row.getTotal());
            vo.setDone(row.getDone());
            vo.setSkipped(row.getSkipped());
            vo.setCompletionRate(row.getCompletionRate());
            vo.setSuccess(row.getSuccess());
            vo.setStreak(row.getStreak());
            return vo;
        }).toList();
    }

    public List<StatsPlanActualVO> planActual(Long userId) {
        return statsMapper.selectPlanActual(userId).stream().map(row -> {
            StatsPlanActualVO vo = new StatsPlanActualVO();
            vo.setPlanId(row.getPlanId());
            vo.setPlanTitle(row.getPlanTitle());
            vo.setPlannedMinutes(row.getPlannedMinutes() == null ? 0 : row.getPlannedMinutes());
            vo.setActualMinutes(row.getActualMinutes() == null ? 0 : row.getActualMinutes());
            return vo;
        }).toList();
    }

    /** CSV 字节流（带 UTF-8 BOM，Excel 直接打开不乱码） */
    public byte[] exportCsv(Long userId, LocalDate start, LocalDate end) {
        LocalDate[] r = normalizeRange(start, end);
        List<CsvRow> rows = statsMapper.selectExportRows(userId, r[0], r[1]);
        StringBuilder sb = new StringBuilder();
        sb.append("日期,分类,开始,结束,分钟,来源,备注\n");
        for (CsvRow row : rows) {
            sb.append(csvCell(row.getBlockDate() == null ? "" : row.getBlockDate().toString())).append(',')
              .append(csvCell(row.getCategory())).append(',')
              .append(csvCell(row.getStartTime())).append(',')
              .append(csvCell(row.getEndTime())).append(',')
              .append(row.getDurationMinutes() == null ? 0 : row.getDurationMinutes()).append(',')
              .append(csvCell(row.getSource())).append(',')
              .append(csvCell(row.getNote())).append('\n');
        }
        return ("\uFEFF" + sb).getBytes(StandardCharsets.UTF_8);
    }

    private String csvCell(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
