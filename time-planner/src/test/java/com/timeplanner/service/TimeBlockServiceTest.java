package com.timeplanner.service;

import com.timeplanner.common.BizException;
import com.timeplanner.dto.TimeBlockRequest;
import com.timeplanner.dto.TimeBlockSummaryVO;
import com.timeplanner.dto.TimeBlockVO;
import com.timeplanner.entity.Category;
import com.timeplanner.entity.TimeBlock;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 时间块服务单元测试（Mockito，不依赖数据库）
 * 重点覆盖（W6 DoD：后端重叠二次校验）：
 *  - 重叠请求必须被后端拒绝（1004），即使前端校验被绕过
 *  - 跨天记录自动按天拆分为多行，各段独立做重叠校验
 *  - 补记（带任务 ID）不得晚于当前时刻，source 写 task:{id}
 *  - 归属校验：不是自己的记录/分类一律 1006
 *  - 修改不支持跨天（1007）；单日概览聚合口径
 */
@ExtendWith(MockitoExtension.class)
class TimeBlockServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long OTHER_USER_ID = 2L;
    private static final Long CATEGORY_ID = 5L;

    @Mock
    private TimeBlockMapper timeBlockMapper;

    @Mock
    private CategoryMapper categoryMapper;

    @InjectMocks
    private TimeBlockService service;

    private final LocalDate today = LocalDate.now();
    private final LocalDate yesterday = today.minusDays(1);

    // ---------- create ----------

    @Test
    @DisplayName("新建同日时间块：落库字段完整，source=manual")
    void createSameDay() {
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(0L);
        when(timeBlockMapper.insert(any(TimeBlock.class))).thenAnswer(inv -> {
            TimeBlock b = inv.getArgument(0);
            b.setId(100L);
            return 1;
        });

        TimeBlockRequest req = request(today.atTime(10, 0), today.atTime(11, 30), null);
        List<TimeBlockVO> vos = service.create(USER_ID, req);

        ArgumentCaptor<TimeBlock> captor = ArgumentCaptor.forClass(TimeBlock.class);
        verify(timeBlockMapper, times(1)).insert(captor.capture());
        TimeBlock saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getCategoryId()).isEqualTo(CATEGORY_ID);
        assertThat(saved.getBlockDate()).isEqualTo(today);
        assertThat(saved.getDurationMinutes()).isEqualTo(90);
        assertThat(saved.getSource()).isEqualTo("manual");

        assertThat(vos).hasSize(1);
        assertThat(vos.get(0).getCategoryName()).isEqualTo("学习");
        assertThat(vos.get(0).getCategoryColor()).isEqualTo("#409EFF");
        assertThat(vos.get(0).getDurationMinutes()).isEqualTo(90);
    }

    @Test
    @DisplayName("新建跨天时间块：23:30-01:00 自动拆分为两行，边界精确到 24:00/00:00")
    void createCrossDaySplits() {
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(0L);
        when(timeBlockMapper.insert(any(TimeBlock.class))).thenAnswer(inv -> {
            TimeBlock b = inv.getArgument(0);
            b.setId(System.nanoTime());
            return 1;
        });

        LocalDateTime start = yesterday.atTime(23, 30);
        LocalDateTime end = today.atTime(1, 0);
        List<TimeBlockVO> vos = service.create(USER_ID, request(start, end, null));

        assertThat(vos).hasSize(2);
        ArgumentCaptor<TimeBlock> captor = ArgumentCaptor.forClass(TimeBlock.class);
        verify(timeBlockMapper, times(2)).insert(captor.capture());

        TimeBlock first = captor.getAllValues().get(0);
        assertThat(first.getBlockDate()).isEqualTo(yesterday);
        assertThat(first.getStartTime()).isEqualTo(start);
        assertThat(first.getEndTime()).isEqualTo(yesterday.plusDays(1).atStartOfDay());
        assertThat(first.getDurationMinutes()).isEqualTo(30);

        TimeBlock second = captor.getAllValues().get(1);
        assertThat(second.getBlockDate()).isEqualTo(today);
        assertThat(second.getStartTime()).isEqualTo(today.atStartOfDay());
        assertThat(second.getEndTime()).isEqualTo(end);
        assertThat(second.getDurationMinutes()).isEqualTo(60);

        // 每一段都要独立做过重叠校验
        verify(timeBlockMapper, times(2)).selectCount(any());
    }

    @Test
    @DisplayName("新建重叠时间块：后端二次校验拒绝 1004，不落库")
    void createOverlapRejected() {
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(USER_ID,
                request(today.atTime(10, 30), today.atTime(11, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1004));

        verify(timeBlockMapper, never()).insert(any(TimeBlock.class));
    }

    @Test
    @DisplayName("新建跨天记录第二段重叠：整单抛 1004，第二段不落库（第一段由 @Transactional 回滚）")
    void createCrossDaySecondSegmentOverlapRejected() {
        stubCategoryOwned();
        // 第一段不重叠，第二段重叠
        when(timeBlockMapper.selectCount(any())).thenReturn(0L, 1L);

        assertThatThrownBy(() -> service.create(USER_ID,
                request(yesterday.atTime(23, 30), today.atTime(1, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1004));

        // 单测层面无真实事务：第一段 insert 已发生（方法标了 @Transactional，
        // 真实库中会随异常整体回滚），但第二段绝不落库
        verify(timeBlockMapper, times(1)).insert(any(TimeBlock.class));
    }

    @Test
    @DisplayName("新建时间倒挂：结束不晚于开始，1001")
    void createEndBeforeStartRejected() {
        assertThatThrownBy(() -> service.create(USER_ID,
                request(today.atTime(11, 0), today.atTime(10, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1001));
    }

    @Test
    @DisplayName("新建跨度超过 7 天：1001 拒绝")
    void createSpanTooLongRejected() {
        assertThatThrownBy(() -> service.create(USER_ID,
                request(today.minusDays(9).atTime(0, 0), today.atTime(0, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1001));
    }

    @Test
    @DisplayName("新建引用他人分类：1006 拒绝（分类按用户隔离）")
    void createOthersCategoryRejected() {
        Category others = category(OTHER_USER_ID);
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(others);

        assertThatThrownBy(() -> service.create(USER_ID,
                request(today.atTime(10, 0), today.atTime(11, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));
    }

    @Test
    @DisplayName("打卡补记晚于当前时刻：1001 拒绝（防绕过前端写未来时间）")
    void createTaskSupplementFutureRejected() {
        LocalDateTime future = LocalDateTime.now().plusHours(2);
        assertThatThrownBy(() -> service.create(USER_ID,
                request(future.minusHours(1), future, 29L)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1001));
    }

    @Test
    @DisplayName("打卡补记合法：source 写 task:{id}，与每日任务关联")
    void createTaskSupplementLinksSource() {
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(0L);
        when(timeBlockMapper.insert(any(TimeBlock.class))).thenAnswer(inv -> {
            TimeBlock b = inv.getArgument(0);
            b.setId(101L);
            return 1;
        });

        List<TimeBlockVO> vos = service.create(USER_ID,
                request(yesterday.atTime(20, 0), yesterday.atTime(21, 0), 29L));

        assertThat(vos).hasSize(1);
        assertThat(vos.get(0).getSource()).isEqualTo("task:29");
    }

    // ---------- update ----------

    @Test
    @DisplayName("修改同日时间块：字段更新、时长重算、重叠校验排除自身")
    void updateSuccess() {
        TimeBlock existing = block(10L, today.atTime(8, 0), today.atTime(9, 0));
        when(timeBlockMapper.selectById(10L)).thenReturn(existing);
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(0L);
        when(timeBlockMapper.updateById(any(TimeBlock.class))).thenReturn(1);

        TimeBlockVO vo = service.update(USER_ID, 10L,
                request(today.atTime(8, 30), today.atTime(10, 0), null));

        ArgumentCaptor<TimeBlock> captor = ArgumentCaptor.forClass(TimeBlock.class);
        verify(timeBlockMapper).updateById(captor.capture());
        assertThat(captor.getValue().getDurationMinutes()).isEqualTo(90);
        assertThat(captor.getValue().getStartTime()).isEqualTo(today.atTime(8, 30));
        assertThat(vo.getDurationMinutes()).isEqualTo(90);
    }

    @Test
    @DisplayName("修改为跨天区间：1007 拒绝，提示先删后录")
    void updateCrossDayRejected() {
        when(timeBlockMapper.selectById(10L)).thenReturn(block(10L, today.atTime(8, 0), today.atTime(9, 0)));

        assertThatThrownBy(() -> service.update(USER_ID, 10L,
                request(today.atTime(23, 30), today.plusDays(1).atTime(1, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1007));
    }

    @Test
    @DisplayName("修改后与其他记录重叠：1004 拒绝，不落库")
    void updateOverlapRejected() {
        when(timeBlockMapper.selectById(10L)).thenReturn(block(10L, today.atTime(8, 0), today.atTime(9, 0)));
        stubCategoryOwned();
        when(timeBlockMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.update(USER_ID, 10L,
                request(today.atTime(10, 0), today.atTime(11, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1004));

        verify(timeBlockMapper, never()).updateById(any(TimeBlock.class));
    }

    @Test
    @DisplayName("修改他人记录：1006 拒绝")
    void updateNotOwnedRejected() {
        when(timeBlockMapper.selectById(10L)).thenReturn(null);

        assertThatThrownBy(() -> service.update(USER_ID, 10L,
                request(today.atTime(10, 0), today.atTime(11, 0), null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));
    }

    // ---------- delete ----------

    @Test
    @DisplayName("删除他人记录：1006 拒绝")
    void deleteNotOwnedRejected() {
        when(timeBlockMapper.selectById(10L)).thenReturn(block(10L, today.atTime(8, 0), today.atTime(9, 0)));

        assertThatThrownBy(() -> service.delete(OTHER_USER_ID, 10L))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));

        verify(timeBlockMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("删除自己的记录：成功")
    void deleteSuccess() {
        when(timeBlockMapper.selectById(10L)).thenReturn(block(10L, today.atTime(8, 0), today.atTime(9, 0)));

        service.delete(USER_ID, 10L);

        verify(timeBlockMapper).deleteById(10L);
    }

    // ---------- summary ----------

    @Test
    @DisplayName("单日概览：总时长/条数/未记录时长/分类聚合降序，已删除分类兜底显示")
    void summaryAggregates() {
        TimeBlock b1 = block(1L, today.atTime(8, 0), today.atTime(9, 0));
        b1.setDurationMinutes(60);
        TimeBlock b2 = block(2L, today.atTime(10, 0), today.atTime(10, 30));
        b2.setDurationMinutes(30);
        TimeBlock b3 = block(3L, today.atTime(14, 0), today.atTime(14, 45));
        b3.setCategoryId(99L);
        b3.setDurationMinutes(45);
        when(timeBlockMapper.selectList(any())).thenReturn(List.of(b1, b2, b3));
        when(categoryMapper.selectList(any())).thenReturn(List.of(category(USER_ID)));

        TimeBlockSummaryVO vo = service.summary(USER_ID, today);

        assertThat(vo.getTotalMinutes()).isEqualTo(135);
        assertThat(vo.getBlockCount()).isEqualTo(3);
        assertThat(vo.getUnrecordedMinutes()).isEqualTo(1440 - 135);
        assertThat(vo.getByCategory()).hasSize(2);
        assertThat(vo.getByCategory().get(0).getCategoryId()).isEqualTo(CATEGORY_ID);
        assertThat(vo.getByCategory().get(0).getMinutes()).isEqualTo(90);
        // 分类已删除（或已不属于该用户）时兜底显示，不让统计接口报错
        assertThat(vo.getByCategory().get(1).getCategoryName()).isEqualTo("已删除分类");
        assertThat(vo.getByCategory().get(1).getCategoryColor()).isEqualTo("#BFBFBF");
    }

    // ---------- 辅助 ----------

    private TimeBlockRequest request(LocalDateTime start, LocalDateTime end, Long taskId) {
        TimeBlockRequest req = new TimeBlockRequest();
        req.setCategoryId(CATEGORY_ID);
        req.setStartTime(start);
        req.setEndTime(end);
        req.setTaskId(taskId);
        return req;
    }

    private TimeBlock block(Long id, LocalDateTime start, LocalDateTime end) {
        TimeBlock b = new TimeBlock();
        b.setId(id);
        b.setUserId(USER_ID);
        b.setCategoryId(CATEGORY_ID);
        b.setBlockDate(start.toLocalDate());
        b.setStartTime(start);
        b.setEndTime(end);
        b.setDurationMinutes((int) java.time.Duration.between(start, end).toMinutes());
        b.setSource("manual");
        return b;
    }

    private Category category(Long userId) {
        Category c = new Category();
        c.setId(CATEGORY_ID);
        c.setUserId(userId);
        c.setName("学习");
        c.setColor("#409EFF");
        return c;
    }

    private void stubCategoryOwned() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(category(USER_ID));
    }
}
