package com.timeplanner.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.dto.DailyDayStatVO;
import com.timeplanner.entity.CheckinStat;
import com.timeplanner.entity.DailyTask;
import com.timeplanner.mapper.CheckinStatMapper;
import com.timeplanner.mapper.DailyTaskMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * 打卡统计服务单元测试（Mockito 内存仓储，不依赖数据库）
 * 重点覆盖修正后的连续天数口径与边界：
 *  - 成功 → 失败 → 成功，第三天应为 1（不是 0）
 *  - 无任务日不中断也不增加，统计行被删除
 *  - 当天尚未完成时，展示用连续天数取截至昨天
 *  - 跨月连续累加
 *  - 完成率与达标判定（全部完成或 ≥80%）
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CheckinStatServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private DailyTaskMapper dailyTaskMapper;

    @Mock
    private CheckinStatMapper checkinStatMapper;

    // 显式构造（两参 = 系统默认时钟）：@InjectMocks 会选带 Clock 的大构造器并注入 null
    private CheckinStatService service;

    private final Map<LocalDate, List<DailyTask>> tasks = new HashMap<>();
    private final Map<LocalDate, CheckinStat> stats = new TreeMap<>();
    private final AtomicLong idSeq = new AtomicLong(1);

    private final LocalDate today = LocalDate.now();
    /** 前天：成功日 */
    private final LocalDate d1 = today.minusDays(2);
    /** 昨天：失败日 / 无任务日 */
    private final LocalDate d2 = today.minusDays(1);

    @BeforeEach
    void setUp() {
        service = new CheckinStatService(checkinStatMapper, dailyTaskMapper);
        // 任务查询：按 wrapper 里的 task_date 返回内存数据
        lenient().when(dailyTaskMapper.selectList(any())).thenAnswer(inv -> {
            QueryWrapper<DailyTask> wrapper = inv.getArgument(0);
            return tasks.getOrDefault(extractDate(wrapper), List.of());
        });

        // 统计查询：区分“按日期等值查询”与“上一有效日（stat_date <）”两种用途
        lenient().when(checkinStatMapper.selectOne(any())).thenAnswer(inv -> {
            QueryWrapper<CheckinStat> wrapper = inv.getArgument(0);
            LocalDate date = extractDate(wrapper);
            if (wrapper.getSqlSegment().contains("stat_date <")) {
                return stats.values().stream()
                        .filter(s -> s.getStatDate().isBefore(date))
                        .filter(s -> s.getTotalCount() != null && s.getTotalCount() > 0)
                        .max(Comparator.comparing(CheckinStat::getStatDate))
                        .orElse(null);
            }
            return stats.get(date);
        });

        lenient().doAnswer(inv -> {
            CheckinStat row = inv.getArgument(0);
            row.setId(idSeq.getAndIncrement());
            stats.put(row.getStatDate(), row);
            return 1;
        }).when(checkinStatMapper).insert(any(CheckinStat.class));

        lenient().doAnswer(inv -> {
            CheckinStat row = inv.getArgument(0);
            stats.put(row.getStatDate(), row);
            return 1;
        }).when(checkinStatMapper).updateById(any(CheckinStat.class));

        lenient().doAnswer(inv -> {
            QueryWrapper<CheckinStat> wrapper = inv.getArgument(0);
            stats.remove(extractDate(wrapper));
            return 1;
        }).when(checkinStatMapper).delete(any());
    }

    @Test
    @DisplayName("成功 → 失败 → 成功：第三天连续天数为 1")
    void successFailSuccessResetsToOne() {
        addTask(d1, DailyTask.STATUS_DONE);
        addTask(d2, DailyTask.STATUS_DONE);
        addTask(d2, DailyTask.STATUS_TODO);
        addTask(today, DailyTask.STATUS_DONE);

        service.recalcRange(USER_ID, d1);

        assertThat(streakOf(d1)).isEqualTo(1);
        assertThat(streakOf(d2)).isZero();
        assertThat(streakOf(today)).isEqualTo(1);
    }

    @Test
    @DisplayName("无任务日：统计行删除，连续天数不中断也不增加")
    void noTaskDayIsSkipped() {
        addTask(d1, DailyTask.STATUS_DONE);
        addTask(today, DailyTask.STATUS_DONE);
        // 预置一条昨天的旧统计行，应被删除
        stats.put(d2, successStat(d2, 2));

        service.recalcRange(USER_ID, d1);

        assertThat(stats).doesNotContainKey(d2);
        assertThat(streakOf(d1)).isEqualTo(1);
        assertThat(streakOf(today)).isEqualTo(2);
    }

    @Test
    @DisplayName("当天尚未完成：currentStreak 仍为截至昨天的值")
    void pendingTodayKeepsYesterdayStreak() {
        stats.put(d2, successStat(d2, 1));
        addTask(today, DailyTask.STATUS_TODO);

        assertThat(service.computeDayStat(USER_ID, today).getSuccess()).isFalse();
        assertThat(service.currentStreak(USER_ID, today)).isEqualTo(1);
    }

    @Test
    @DisplayName("未来日期不参与连续天数：查询未来日期按今天计算")
    void futureDateDoesNotParticipate() {
        LocalDate tomorrow = today.plusDays(1);
        addTask(today, DailyTask.STATUS_DONE);
        addTask(tomorrow, DailyTask.STATUS_DONE);
        // 今天已结算为 streak = 1
        stats.put(today, successStat(today, 1));

        // 若未来日期参与计算会被算成 2
        assertThat(service.currentStreak(USER_ID, tomorrow)).isEqualTo(1);
    }

    @Test
    @DisplayName("跨月连续：上月倒数第二天 / 上月最后一天 / 本月第一天 依次为 1 / 2 / 3")
    void streakAccumulatesAcrossMonth() {
        // 取相对今天的月界，保证不受运行日期影响
        LocalDate firstOfMonth = today.withDayOfMonth(1);
        LocalDate lastOfPrevMonth = firstOfMonth.minusDays(1);
        LocalDate dayBeforePrev = lastOfPrevMonth.minusDays(1);
        addTask(dayBeforePrev, DailyTask.STATUS_DONE);
        addTask(lastOfPrevMonth, DailyTask.STATUS_DONE);
        addTask(firstOfMonth, DailyTask.STATUS_DONE);

        service.recalcRange(USER_ID, dayBeforePrev);

        assertThat(streakOf(dayBeforePrev)).isEqualTo(1);
        assertThat(streakOf(lastOfPrevMonth)).isEqualTo(2);
        assertThat(streakOf(firstOfMonth)).isEqualTo(3);
    }

    @Test
    @DisplayName("完成率：4/5=80% 达标，2/3（含跳过）=66.67% 不达标，全完成达标")
    void completionRateAndSuccessRule() {
        LocalDate rateDay = LocalDate.of(2026, 9, 20);
        for (int i = 0; i < 4; i++) {
            addTask(rateDay, DailyTask.STATUS_DONE);
        }
        addTask(rateDay, DailyTask.STATUS_TODO);

        DailyDayStatVO rate80 = service.computeDayStat(USER_ID, rateDay);
        assertThat(rate80.getCompletionRate()).isEqualByComparingTo(new BigDecimal("80.00"));
        assertThat(rate80.getSuccess()).isTrue();

        LocalDate skipDay = LocalDate.of(2026, 9, 21);
        addTask(skipDay, DailyTask.STATUS_DONE);
        addTask(skipDay, DailyTask.STATUS_DONE);
        addTask(skipDay, DailyTask.STATUS_SKIPPED);

        DailyDayStatVO rate66 = service.computeDayStat(USER_ID, skipDay);
        assertThat(rate66.getSkipped()).isEqualTo(1);
        assertThat(rate66.getCompletionRate()).isEqualByComparingTo(new BigDecimal("66.67"));
        assertThat(rate66.getSuccess()).isFalse();

        LocalDate allDone = LocalDate.of(2026, 9, 22);
        addTask(allDone, DailyTask.STATUS_DONE);
        addTask(allDone, DailyTask.STATUS_DONE);
        assertThat(service.computeDayStat(USER_ID, allDone).getSuccess()).isTrue();
    }

    @Test
    @DisplayName("无任务日快照：全零、未达标，且不落库")
    void emptyDaySnapshotIsZero() {
        LocalDate empty = LocalDate.of(2026, 9, 25);

        DailyDayStatVO live = service.computeDayStat(USER_ID, empty);
        assertThat(live.getTotal()).isZero();
        assertThat(live.getCompletionRate()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(live.getSuccess()).isFalse();
        assertThat(stats).doesNotContainKey(empty);

        // 未落库的日期读取也返回全零快照
        DailyDayStatVO stored = service.storedDayStat(USER_ID, empty);
        assertThat(stored.getTotal()).isZero();
        assertThat(stored.getSuccess()).isFalse();
    }

    // ---------- 内部辅助 ----------

    private void addTask(LocalDate date, String status) {
        DailyTask task = new DailyTask();
        task.setId(idSeq.getAndIncrement());
        task.setUserId(USER_ID);
        task.setTaskDate(date);
        task.setTitle("task");
        task.setSource(DailyTask.SOURCE_MANUAL);
        task.setStatus(status);
        tasks.computeIfAbsent(date, k -> new ArrayList<>()).add(task);
    }

    private CheckinStat successStat(LocalDate date, int streak) {
        CheckinStat row = new CheckinStat();
        row.setUserId(USER_ID);
        row.setStatDate(date);
        row.setTotalCount(1);
        row.setDoneCount(1);
        row.setSkippedCount(0);
        row.setCompletionRate(new BigDecimal("100.00"));
        row.setSuccess(1);
        row.setStreak(streak);
        return row;
    }

    private int streakOf(LocalDate date) {
        CheckinStat row = stats.get(date);
        assertThat(row).as("缺少 %s 的统计行", date).isNotNull();
        return row.getStreak();
    }

    private LocalDate extractDate(QueryWrapper<?> wrapper) {
        // 先触发一次 SQL 渲染，MyBatis-Plus 才会填充 paramNameValuePairs
        wrapper.getSqlSegment();
        return wrapper.getParamNameValuePairs().values().stream()
                .filter(v -> v instanceof LocalDate)
                .map(v -> (LocalDate) v)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("wrapper 中未找到日期参数：" + wrapper.getSqlSegment()));
    }
}
