package com.timeplanner.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.dto.CategoryStatVO;
import com.timeplanner.dto.TimeBlockRequest;
import com.timeplanner.dto.TimeBlockSummaryVO;
import com.timeplanner.dto.TimeBlockVO;
import com.timeplanner.entity.Category;
import com.timeplanner.entity.TimeBlock;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 时间块服务（模块 B 核心）
 * 关键规则：
 *  1. 1 分钟粒度，不做对齐
 *  2. 跨天记录自动按天拆分（如 23:30-01:00 → 23:30-24:00 与 00:00-01:00 两条）
 *  3. 重叠校验在后端二次校验，前端校验不算数
 *  4. 所有操作强制按 JWT 中的 userId 归属，不信任前端传入的用户 ID
 */
@Service
public class TimeBlockService {

    /** 单次录入最大跨度（天），防误操作 */
    private static final int MAX_SPAN_DAYS = 7;

    /** 打卡补记来源标记前缀，source 形如 task:29 */
    private static final String TASK_SOURCE_PREFIX = "task:";

    private final TimeBlockMapper timeBlockMapper;
    private final CategoryMapper categoryMapper;

    public TimeBlockService(TimeBlockMapper timeBlockMapper, CategoryMapper categoryMapper) {
        this.timeBlockMapper = timeBlockMapper;
        this.categoryMapper = categoryMapper;
    }

    /** 新建：跨天自动拆分，任一段冲突则整体回滚 */
    @Transactional(rollbackFor = Exception.class)
    public List<TimeBlockVO> create(Long userId, TimeBlockRequest req) {
        validate(req);
        checkRecordNotFuture(req);
        Category category = getOwnedCategory(userId, req.getCategoryId());

        LocalDateTime start = req.getStartTime();
        LocalDateTime end = req.getEndTime();
        List<TimeBlock> created = new ArrayList<>();

        LocalDate cursor = start.toLocalDate();
        LocalDate lastDay = end.toLocalDate();
        while (!cursor.isAfter(lastDay)) {
            LocalDateTime segStart = cursor.equals(start.toLocalDate()) ? start : cursor.atStartOfDay();
            LocalDateTime segEnd = cursor.equals(lastDay) ? end : cursor.plusDays(1).atStartOfDay();
            int minutes = (int) Duration.between(segStart, segEnd).toMinutes();
            if (minutes > 0) {
                checkOverlap(userId, cursor, segStart, segEnd, null);
                TimeBlock block = new TimeBlock();
                block.setUserId(userId);
                block.setCategoryId(req.getCategoryId());
                block.setBlockDate(cursor);
                block.setStartTime(segStart);
                block.setEndTime(segEnd);
                block.setDurationMinutes(minutes);
                block.setNote(req.getNote());
                block.setSource(req.getTaskId() == null ? "manual" : TASK_SOURCE_PREFIX + req.getTaskId());
                timeBlockMapper.insert(block);
                created.add(block);
            }
            cursor = cursor.plusDays(1);
        }

        return created.stream().map(b -> toVO(b, category)).toList();
    }

    /** 修改：不支持跨天（跨天请先删除再重新录入） */
    @Transactional(rollbackFor = Exception.class)
    public TimeBlockVO update(Long userId, Long id, TimeBlockRequest req) {
        TimeBlock block = getOwned(userId, id);
        validate(req);
        checkRecordNotFuture(req);

        LocalDate startDate = req.getStartTime().toLocalDate();
        if (!startDate.equals(req.getEndTime().toLocalDate())) {
            throw new BizException(1007, "修改不支持跨天，请先删除该记录后重新录入");
        }

        Category category = getOwnedCategory(userId, req.getCategoryId());
        int minutes = (int) Duration.between(req.getStartTime(), req.getEndTime()).toMinutes();
        checkOverlap(userId, startDate, req.getStartTime(), req.getEndTime(), id);

        block.setCategoryId(req.getCategoryId());
        block.setBlockDate(startDate);
        block.setStartTime(req.getStartTime());
        block.setEndTime(req.getEndTime());
        block.setDurationMinutes(minutes);
        block.setNote(req.getNote());
        // 只带任务 ID 时更新关联；普通编辑不动来源，避免打断已有的补记关联
        if (req.getTaskId() != null) {
            block.setSource(TASK_SOURCE_PREFIX + req.getTaskId());
        }
        timeBlockMapper.updateById(block);
        return toVO(block, category);
    }

    public void delete(Long userId, Long id) {
        getOwned(userId, id);
        timeBlockMapper.deleteById(id);
    }

    /** 按日期查询 */
    public List<TimeBlockVO> listByDate(Long userId, LocalDate date) {
        List<TimeBlock> blocks = timeBlockMapper.selectList(new QueryWrapper<TimeBlock>()
                .eq("user_id", userId).eq("block_date", date).orderByAsc("start_time"));
        return toVOList(blocks, userId);
    }

    /** 按区间查询（统计与后续模块复用） */
    public List<TimeBlockVO> listByRange(Long userId, LocalDate start, LocalDate end) {
        List<TimeBlock> blocks = timeBlockMapper.selectList(new QueryWrapper<TimeBlock>()
                .eq("user_id", userId).between("block_date", start, end).orderByAsc("start_time"));
        return toVOList(blocks, userId);
    }

    /** 某日概览：总时长、未记录时长、按分类聚合 */
    public TimeBlockSummaryVO summary(Long userId, LocalDate date) {
        List<TimeBlock> blocks = timeBlockMapper.selectList(new QueryWrapper<TimeBlock>()
                .eq("user_id", userId).eq("block_date", date).orderByAsc("start_time"));
        Map<Long, Category> cats = categoryMap(userId);

        int total = blocks.stream().mapToInt(TimeBlock::getDurationMinutes).sum();
        Map<Long, Integer> minutesByCat = new LinkedHashMap<>();
        for (TimeBlock b : blocks) {
            minutesByCat.merge(b.getCategoryId(), b.getDurationMinutes(), Integer::sum);
        }

        TimeBlockSummaryVO vo = new TimeBlockSummaryVO();
        vo.setDate(date);
        vo.setTotalMinutes(total);
        vo.setBlockCount(blocks.size());
        vo.setUnrecordedMinutes(Math.max(0, 1440 - total));
        vo.setByCategory(minutesByCat.entrySet().stream().map(entry -> {
            Category c = cats.get(entry.getKey());
            CategoryStatVO stat = new CategoryStatVO();
            stat.setCategoryId(entry.getKey());
            stat.setCategoryName(c == null ? "已删除分类" : c.getName());
            stat.setCategoryColor(c == null ? "#BFBFBF" : c.getColor());
            stat.setMinutes(entry.getValue());
            return stat;
        }).sorted((a, b) -> b.getMinutes() - a.getMinutes()).toList());
        return vo;
    }

    // ---------- 内部方法 ----------

    private void validate(TimeBlockRequest req) {
        if (!req.getEndTime().isAfter(req.getStartTime())) {
            throw new BizException(1001, "结束时间必须晚于开始时间");
        }
        long spanDays = Duration.between(req.getStartTime(), req.getEndTime()).toDays();
        if (spanDays > MAX_SPAN_DAYS) {
            throw new BizException(1001, "单次录入跨度不能超过 " + MAX_SPAN_DAYS + " 天");
        }
        if (Duration.between(req.getStartTime(), req.getEndTime()).toMinutes() < 1) {
            throw new BizException(1001, "时长至少 1 分钟");
        }
    }

    /** 补记（带任务 ID）不得晚于当前时刻，防止绕过前端写入未来时间 */
    private void checkRecordNotFuture(TimeBlockRequest req) {
        if (req.getTaskId() != null && req.getEndTime().isAfter(LocalDateTime.now())) {
            throw new BizException(1001, "补记时间不能晚于当前时间");
        }
    }

    /** 重叠校验：区间相交即拒绝（后端二次校验，前端校验不可信） */
    private void checkOverlap(Long userId, LocalDate date, LocalDateTime start, LocalDateTime end, Long excludeId) {
        Long count = timeBlockMapper.selectCount(new QueryWrapper<TimeBlock>()
                .eq("user_id", userId)
                .eq("block_date", date)
                .lt("start_time", end)
                .gt("end_time", start)
                .ne(excludeId != null, "id", excludeId));
        if (count != null && count > 0) {
            throw new BizException(1004, "时间块与已有记录重叠（" + date + " "
                    + start.toLocalTime() + "~" + end.toLocalTime() + "），请调整时间");
        }
    }

    /** 归属校验：不是自己的记录一律拒绝 */
    public TimeBlock getOwned(Long userId, Long id) {
        TimeBlock block = timeBlockMapper.selectById(id);
        if (block == null || !block.getUserId().equals(userId)) {
            throw new BizException(1006, "记录不存在或无权限");
        }
        return block;
    }

    private Category getOwnedCategory(Long userId, Long categoryId) {
        Category c = categoryMapper.selectById(categoryId);
        if (c == null || !c.getUserId().equals(userId)) {
            throw new BizException(1006, "分类不存在或无权限");
        }
        return c;
    }

    private Map<Long, Category> categoryMap(Long userId) {
        return categoryMapper.selectList(new QueryWrapper<Category>().eq("user_id", userId))
                .stream().collect(Collectors.toMap(Category::getId, Function.identity(), (a, b) -> a));
    }

    private List<TimeBlockVO> toVOList(List<TimeBlock> blocks, Long userId) {
        Map<Long, Category> cats = categoryMap(userId);
        return blocks.stream().map(b -> {
            Category c = cats.get(b.getCategoryId());
            return toVO(b, c == null ? new Category() : c);
        }).toList();
    }

    private TimeBlockVO toVO(TimeBlock b, Category c) {
        TimeBlockVO vo = new TimeBlockVO();
        vo.setId(b.getId());
        vo.setCategoryId(b.getCategoryId());
        vo.setCategoryName(c.getName());
        vo.setCategoryColor(c.getColor());
        vo.setBlockDate(b.getBlockDate());
        vo.setStartTime(b.getStartTime());
        vo.setEndTime(b.getEndTime());
        vo.setDurationMinutes(b.getDurationMinutes());
        vo.setNote(b.getNote());
        vo.setSource(b.getSource());
        return vo;
    }
}
