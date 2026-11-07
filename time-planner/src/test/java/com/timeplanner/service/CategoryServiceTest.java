package com.timeplanner.service;

import com.timeplanner.common.BizException;
import com.timeplanner.dto.CategoryRequest;
import com.timeplanner.dto.CategoryVO;
import com.timeplanner.entity.Category;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 时间分类服务单元测试（Mockito，不依赖数据库）
 * 重点覆盖：
 *  - 首次访问自动预置 8 个常用分类（上手成本）
 *  - 同名分类拒绝（1003），修改时排除自身
 *  - 被时间记录引用的分类不可删除（1005，数据完整性）
 *  - 归属校验：不是自己的分类一律 1006（分类按用户隔离）
 */
@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long CATEGORY_ID = 5L;

    @Mock
    private CategoryMapper categoryMapper;

    @Mock
    private TimeBlockMapper timeBlockMapper;

    @InjectMocks
    private CategoryService service;

    // ---------- list ----------

    @Test
    @DisplayName("首次访问分类列表：自动预置 8 个常用分类后返回")
    void listByUserInitializesPresets() {
        Category study = category("学习", 1);
        when(categoryMapper.selectList(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(study, category("工作", 2), category("睡眠", 3),
                        category("饮食", 4), category("通勤", 5), category("运动", 6),
                        category("娱乐", 7), category("其他", 8)));
        when(categoryMapper.insert(any(Category.class))).thenAnswer(inv -> 1);

        List<CategoryVO> vos = service.listByUser(USER_ID);

        assertThat(vos).hasSize(8);
        verify(categoryMapper, times(8)).insert(any(Category.class));
        // 预置分类必须归属当前用户
        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper, times(8)).insert(captor.capture());
        assertThat(captor.getAllValues()).allMatch(c -> USER_ID.equals(c.getUserId()));
        assertThat(vos.get(0).getName()).isEqualTo("学习");
    }

    @Test
    @DisplayName("已有分类：直接返回，不触发预置")
    void listByUserSkipsPresetWhenPresent() {
        when(categoryMapper.selectList(any())).thenReturn(List.of(category("学习", 1)));

        List<CategoryVO> vos = service.listByUser(USER_ID);

        assertThat(vos).hasSize(1);
        verify(categoryMapper, never()).insert(any(Category.class));
    }

    // ---------- create ----------

    @Test
    @DisplayName("新建同名分类：1003 拒绝")
    void createDuplicateNameRejected() {
        when(categoryMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(USER_ID, request("学习", null, null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1003));

        verify(categoryMapper, never()).insert(any(Category.class));
    }

    @Test
    @DisplayName("新建分类：色值/排序缺省兜底，scope=user、isStudy=0")
    void createSuccessWithDefaults() {
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.insert(any(Category.class))).thenAnswer(inv -> {
            Category c = inv.getArgument(0);
            c.setId(CATEGORY_ID);
            return 1;
        });

        Long id = service.create(USER_ID, request("  摸鱼  ", "  ", null, null));

        assertThat(id).isEqualTo(CATEGORY_ID);
        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).insert(captor.capture());
        Category saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getName()).isEqualTo("  摸鱼  ");
        assertThat(saved.getColor()).isEqualTo("#409EFF");
        assertThat(saved.getSort()).isEqualTo(99);
        assertThat(saved.getScope()).isEqualTo("user");
        assertThat(saved.getIsStudy()).isEqualTo(0);
    }

    // ---------- update ----------

    @Test
    @DisplayName("修改分类：重名（排除自身）1003 拒绝")
    void updateDuplicateNameRejected() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(category("学习", 1));
        when(categoryMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.update(USER_ID, CATEGORY_ID,
                request("工作", null, null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1003));

        verify(categoryMapper, never()).updateById(any(Category.class));
    }

    @Test
    @DisplayName("修改分类：非空字段生效，null 字段不动")
    void updateSuccessPartial() {
        Category existing = category("学习", 1);
        existing.setColor("#409EFF");
        existing.setSort(1);
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(existing);
        when(categoryMapper.selectCount(any())).thenReturn(0L);
        when(categoryMapper.updateById(any(Category.class))).thenReturn(1);

        service.update(USER_ID, CATEGORY_ID, request("深度学习", "#F5222D", 3, "备注"));

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryMapper).updateById(captor.capture());
        Category saved = captor.getValue();
        assertThat(saved.getName()).isEqualTo("深度学习");
        assertThat(saved.getColor()).isEqualTo("#F5222D");
        assertThat(saved.getSort()).isEqualTo(3);
        assertThat(saved.getDescription()).isEqualTo("备注");
    }

    @Test
    @DisplayName("修改他人分类：1006 拒绝")
    void updateNotOwnedRejected() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.update(USER_ID, CATEGORY_ID,
                request("学习", null, null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));
    }

    // ---------- delete ----------

    @Test
    @DisplayName("删除被时间记录引用的分类：1005 拒绝，提示剩余记录数")
    void deleteInUseRejected() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(category("学习", 1));
        when(timeBlockMapper.selectCount(any())).thenReturn(3L);

        assertThatThrownBy(() -> service.delete(USER_ID, CATEGORY_ID))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1005));

        verify(categoryMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("删除未被引用的分类：成功")
    void deleteSuccess() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(category("学习", 1));
        when(timeBlockMapper.selectCount(any())).thenReturn(0L);

        service.delete(USER_ID, CATEGORY_ID);

        verify(categoryMapper).deleteById(CATEGORY_ID);
    }

    @Test
    @DisplayName("删除他人分类：1006 拒绝")
    void deleteNotOwnedRejected() {
        when(categoryMapper.selectById(CATEGORY_ID)).thenReturn(null);

        assertThatThrownBy(() -> service.delete(USER_ID, CATEGORY_ID))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getCode()).isEqualTo(1006));

        verify(categoryMapper, never()).deleteById(any(Long.class));
    }

    // ---------- 辅助 ----------

    private CategoryRequest request(String name, String color, Integer sort, String description) {
        CategoryRequest req = new CategoryRequest();
        req.setName(name);
        req.setColor(color);
        req.setSort(sort);
        req.setDescription(description);
        return req;
    }

    private Category category(String name, int sort) {
        Category c = new Category();
        c.setId(CATEGORY_ID);
        c.setUserId(USER_ID);
        c.setName(name);
        c.setColor("#409EFF");
        c.setSort(sort);
        return c;
    }
}
