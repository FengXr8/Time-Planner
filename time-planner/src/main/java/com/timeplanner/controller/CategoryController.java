package com.timeplanner.controller;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.dto.CategoryRequest;
import com.timeplanner.dto.CategoryVO;
import com.timeplanner.service.CategoryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 时间分类接口（模块 B / FR-B1）
 * currentUserId 由 PermissionInterceptor 解析 JWT 后写入请求属性，不取自请求体
 * 权限：读 category:view，写 category:edit（分类为用户私有，普通用户亦持有写权限）
 */
@RestController
@RequestMapping("/api/categories")
@RequirePermission("category:view")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    /** 我的分类列表（首次自动预置） */
    @GetMapping
    @RequirePermission("category:view")
    public Result<List<CategoryVO>> list(@RequestAttribute("currentUserId") Long userId) {
        return Result.ok(categoryService.listByUser(userId));
    }

    @PostMapping
    @RequirePermission("category:edit")
    public Result<Long> create(@RequestAttribute("currentUserId") Long userId,
                               @Valid @RequestBody CategoryRequest req) {
        return Result.ok(categoryService.create(userId, req));
    }

    @PutMapping("/{id}")
    @RequirePermission("category:edit")
    public Result<Void> update(@RequestAttribute("currentUserId") Long userId,
                               @PathVariable Long id,
                               @Valid @RequestBody CategoryRequest req) {
        categoryService.update(userId, id, req);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    @RequirePermission("category:edit")
    public Result<Void> delete(@RequestAttribute("currentUserId") Long userId,
                               @PathVariable Long id) {
        categoryService.delete(userId, id);
        return Result.ok();
    }
}
