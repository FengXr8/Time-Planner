package com.timeplanner.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.BizException;
import com.timeplanner.dto.CategoryRequest;
import com.timeplanner.dto.CategoryVO;
import com.timeplanner.entity.Category;
import com.timeplanner.entity.TimeBlock;
import com.timeplanner.mapper.CategoryMapper;
import com.timeplanner.mapper.TimeBlockMapper;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

/**
 * 时间分类服务（用户私有）
 * 用户首次访问分类列表时自动预置一套常用分类，降低上手成本
 */
@Service
public class CategoryService {

    /** 预置分类：名称 + 配色 */
    private static final String[][] PRESET = {
        {"学习", "#409EFF"},
        {"工作", "#36CFC9"},
        {"睡眠", "#9254DE"},
        {"饮食", "#FF9C6E"},
        {"通勤", "#73D13D"},
        {"运动", "#F5222D"},
        {"娱乐", "#FFC53D"},
        {"其他", "#BFBFBF"}
    };

    private final CategoryMapper categoryMapper;
    private final TimeBlockMapper timeBlockMapper;

    public CategoryService(CategoryMapper categoryMapper, TimeBlockMapper timeBlockMapper) {
        this.categoryMapper = categoryMapper;
        this.timeBlockMapper = timeBlockMapper;
    }

    /** 当前用户分类列表（无分类时自动预置） */
    public List<CategoryVO> listByUser(Long userId) {
        List<Category> list = queryList(userId);
        if (list.isEmpty()) {
            initPreset(userId);
            list = queryList(userId);
        }
        return list.stream().map(this::toVO).toList();
    }

    public Long create(Long userId, CategoryRequest req) {
        Long dup = categoryMapper.selectCount(new QueryWrapper<Category>()
                .eq("user_id", userId).eq("name", req.getName()));
        if (dup != null && dup > 0) {
            throw new BizException(1003, "分类已存在：" + req.getName());
        }
        Category c = new Category();
        c.setUserId(userId);
        c.setName(req.getName());
        c.setColor(req.getColor() == null || req.getColor().isBlank() ? "#409EFF" : req.getColor());
        c.setSort(req.getSort() == null ? 99 : req.getSort());
        c.setIsStudy(0);
        c.setScope("user");
        c.setDescription(req.getDescription());
        categoryMapper.insert(c);
        return c.getId();
    }

    public void update(Long userId, Long id, CategoryRequest req) {
        Category c = getOwned(userId, id);
        if (req.getName() != null && !req.getName().isBlank()) {
            Long dup = categoryMapper.selectCount(new QueryWrapper<Category>()
                    .eq("user_id", userId).eq("name", req.getName()).ne("id", id));
            if (dup != null && dup > 0) {
                throw new BizException(1003, "分类已存在：" + req.getName());
            }
            c.setName(req.getName());
        }
        if (req.getColor() != null && !req.getColor().isBlank()) {
            c.setColor(req.getColor());
        }
        if (req.getSort() != null) {
            c.setSort(req.getSort());
        }
        if (req.getDescription() != null) {
            c.setDescription(req.getDescription());
        }
        categoryMapper.updateById(c);
    }

    public void delete(Long userId, Long id) {
        getOwned(userId, id);
        Long used = timeBlockMapper.selectCount(new QueryWrapper<TimeBlock>().eq("category_id", id));
        if (used != null && used > 0) {
            throw new BizException(1005, "该分类下还有 " + used + " 条时间记录，不能删除");
        }
        categoryMapper.deleteById(id);
    }

    /** 归属校验：不是自己的分类一律拒绝 */
    public Category getOwned(Long userId, Long id) {
        Category c = categoryMapper.selectById(id);
        if (c == null || !c.getUserId().equals(userId)) {
            throw new BizException(1006, "分类不存在或无权限");
        }
        return c;
    }

    private List<Category> queryList(Long userId) {
        return categoryMapper.selectList(new QueryWrapper<Category>()
                .eq("user_id", userId).orderByAsc("sort").orderByAsc("id"));
    }

    private void initPreset(Long userId) {
        Arrays.stream(PRESET).forEach(preset -> {
            Category c = new Category();
            c.setUserId(userId);
            c.setName(preset[0]);
            c.setColor(preset[1]);
            c.setSort(Arrays.asList(PRESET).indexOf(preset) + 1);
            c.setScope("user");
            categoryMapper.insert(c);
        });
    }

    private CategoryVO toVO(Category c) {
        CategoryVO vo = new CategoryVO();
        vo.setId(c.getId());
        vo.setName(c.getName());
        vo.setColor(c.getColor());
        vo.setSort(c.getSort());
        vo.setDescription(c.getDescription());
        return vo;
    }
}
