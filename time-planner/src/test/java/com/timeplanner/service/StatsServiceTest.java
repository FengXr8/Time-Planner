package com.timeplanner.service;

import com.timeplanner.dto.StatsOverviewVO;
import com.timeplanner.dto.StatsPlanActualVO;
import com.timeplanner.mapper.StatsMapper;
import com.timeplanner.mapper.StatsMapper.CategoryRow;
import com.timeplanner.mapper.StatsMapper.CsvRow;
import com.timeplanner.mapper.StatsMapper.DailyRow;
import com.timeplanner.mapper.StatsMapper.PlanActualRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 模块 F 统计服务单元测试（Mockito，不依赖数据库）
 * 口径单一事实来源：
 *  - 投入分钟 = SUM(time_block.duration_minutes)，按 user + 区间过滤
 *  - 完成率 = checkin_stat 历史快照（本测试只验证 service 透传，不落库逻辑在 CheckinStatServiceTest）
 *  - 计划 vs 实际：planned 与 actual 为空时归 0
 *  - CSV：UTF-8 BOM + 单元格转义
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StatsServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private StatsMapper statsMapper;

    @InjectMocks
    private StatsService service;

    @Test
    @DisplayName("normalizeRange：起止为空时默认近 30 天，末天为今天")
    void normalizeRange_defaultsToLast30Days() {
        LocalDate[] r = service.normalizeRange(null, null);
        assertThat(r[1]).isEqualTo(LocalDate.now());
        assertThat(r[0]).isEqualTo(LocalDate.now().minusDays(29));
    }

    @Test
    @DisplayName("normalizeRange：起止倒置时自动交换")
    void normalizeRange_swapsInverted() {
        LocalDate start = LocalDate.of(2026, 7, 10);
        LocalDate end = LocalDate.of(2026, 7, 1);
        LocalDate[] r = service.normalizeRange(start, end);
        assertThat(r[0]).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(r[1]).isEqualTo(LocalDate.of(2026, 7, 10));
    }

    @Test
    @DisplayName("normalizeRange：超过 366 天时把 end 截断到 start + 365 天")
    void normalizeRange_clampsTo366Days() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2027, 12, 31);
        LocalDate[] r = service.normalizeRange(start, end);
        assertThat(r[0]).isEqualTo(start);
        assertThat(r[1]).isEqualTo(start.plusDays(365));
    }

    @Test
    @DisplayName("overview：总分钟=各分类之和，记录天数=按日行数，日均=总/区间天数，最长连续来自 mapper")
    void overview_aggregatesCorrectly() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        LocalDate end = LocalDate.of(2026, 7, 3);

        when(statsMapper.selectMinutesByCategory(eq(USER_ID), eq(start), eq(end)))
                .thenReturn(List.of(catRow(1L, "学习", "#3b82f6", 100),
                        catRow(2L, "运动", "#10b981", 50),
                        catRow(null, "已删除分类", "#BFBFBF", 30)));
        when(statsMapper.selectMinutesByDate(eq(USER_ID), eq(start), eq(end)))
                .thenReturn(List.of(dailyRow(start, 100, 3),
                        dailyRow(start.plusDays(1), 80, 2)));
        when(statsMapper.selectMaxStreak(eq(USER_ID), eq(start), eq(end))).thenReturn(5);

        StatsOverviewVO vo = service.overview(USER_ID, start, end);

        assertThat(vo.getTotalMinutes()).isEqualTo(180);
        assertThat(vo.getRecordDays()).isEqualTo(2);
        assertThat(vo.getRangeDays()).isEqualTo(3);
        assertThat(vo.getAvgMinutesPerDay()).isEqualTo(60);
        assertThat(vo.getMaxStreak()).isEqualTo(5);
    }

    @Test
    @DisplayName("category：透传分类行，已删除分类名称由 SQL COALESCE 填充为『已删除分类』")
    void category_mapsRows() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        LocalDate end = LocalDate.of(2026, 7, 3);
        when(statsMapper.selectMinutesByCategory(eq(USER_ID), any(), any()))
                .thenReturn(List.of(catRow(null, "已删除分类", "#BFBFBF", 30)));

        assertThat(service.category(USER_ID, start, end))
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.getCategoryId()).isNull();
                    assertThat(c.getCategoryName()).isEqualTo("已删除分类");
                    assertThat(c.getMinutes()).isEqualTo(30);
                });
    }

    @Test
    @DisplayName("planActual：planned / actual 为 null 时归 0")
    void planActual_nullsToZero() {
        when(statsMapper.selectPlanActual(USER_ID))
                .thenReturn(List.of(planActualRow(1L, "考研复习", null, null)));

        StatsPlanActualVO vo = service.planActual(USER_ID).get(0);
        assertThat(vo.getPlanId()).isEqualTo(1L);
        assertThat(vo.getPlanTitle()).isEqualTo("考研复习");
        assertThat(vo.getPlannedMinutes()).isZero();
        assertThat(vo.getActualMinutes()).isZero();
    }

    @Test
    @DisplayName("exportCsv：含 UTF-8 BOM，逗号/引号/换行被正确转义")
    void exportCsv_bomAndEscaping() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        LocalDate end = LocalDate.of(2026, 7, 3);
        CsvRow row = new CsvRow();
        row.setBlockDate(LocalDate.of(2026, 7, 1));
        row.setCategory("学习,考研");          // 含逗号
        row.setStartTime("08:00");
        row.setEndTime("09:30");
        row.setDurationMinutes(90);
        row.setSource("manual");
        row.setNote("备注\"含引号\n换行");     // 含引号与换行
        when(statsMapper.selectExportRows(eq(USER_ID), any(), any()))
                .thenReturn(List.of(row));

        byte[] bytes = service.exportCsv(USER_ID, start, end);
        String text = new String(bytes, StandardCharsets.UTF_8);

        // BOM
        assertThat(text.startsWith("\uFEFF")).isTrue();
        // 表头
        assertThat(text).contains("日期,分类,开始,结束,分钟,来源,备注");
        // 逗号字段被双引号包裹
        assertThat(text).contains("\"学习,考研\"");
        // 引号转义为两个引号，整体被双引号包裹
        assertThat(text).contains("\"备注\"\"含引号\n换行\"");
    }

    // ---------- 辅助构造 ----------

    private CategoryRow catRow(Long id, String name, String color, Integer minutes) {
        CategoryRow row = new CategoryRow();
        row.setCategoryId(id);
        row.setCategoryName(name);
        row.setCategoryColor(color);
        row.setMinutes(minutes);
        return row;
    }

    private DailyRow dailyRow(LocalDate date, Integer minutes, Integer blockCount) {
        DailyRow row = new DailyRow();
        row.setDate(date);
        row.setMinutes(minutes);
        row.setBlockCount(blockCount);
        return row;
    }

    private PlanActualRow planActualRow(Long planId, String title, Integer planned, Integer actual) {
        PlanActualRow row = new PlanActualRow();
        row.setPlanId(planId);
        row.setPlanTitle(title);
        row.setPlannedMinutes(planned);
        row.setActualMinutes(actual);
        return row;
    }
}
