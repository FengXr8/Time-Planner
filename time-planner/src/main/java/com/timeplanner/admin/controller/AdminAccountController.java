package com.timeplanner.admin.controller;

import com.timeplanner.admin.dto.AdminCreateAccountRequest;
import com.timeplanner.admin.dto.AdminResetPasswordRequest;
import com.timeplanner.admin.dto.AdminUpdateAccountRequest;
import com.timeplanner.admin.service.AdminAccountService;
import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.entity.Role;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员账号维护接口
 * 权限：查看 user:list（与既有账号列表一致），维护 user:edit
 * 列表沿用既有 GET /api/admin/users，本控制器只承载写操作与角色选项。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    public AdminAccountController(AdminAccountService adminAccountService) {
        this.adminAccountService = adminAccountService;
    }

    /** 角色选项（新增/编辑弹窗用） */
    @GetMapping("/roles")
    @RequirePermission("user:list")
    public Result<List<Role>> listRoles() {
        return Result.ok(adminAccountService.listRoles());
    }

    /** 新增账号 */
    @PostMapping("/accounts")
    @RequirePermission("user:edit")
    public Result<Long> create(@Valid @RequestBody AdminCreateAccountRequest req) {
        return Result.ok(adminAccountService.create(req));
    }

    /** 编辑账号：昵称 + 角色 */
    @PutMapping("/accounts/{id}")
    @RequirePermission("user:edit")
    public Result<Void> update(@PathVariable Long id,
                               @RequestAttribute("currentUserId") Long currentUserId,
                               @Valid @RequestBody AdminUpdateAccountRequest req) {
        adminAccountService.update(id, currentUserId, req);
        return Result.ok();
    }

    /** 重置密码 */
    @PutMapping("/accounts/{id}/password")
    @RequirePermission("user:edit")
    public Result<Void> resetPassword(@PathVariable Long id,
                                      @Valid @RequestBody AdminResetPasswordRequest req) {
        adminAccountService.resetPassword(id, req.getPassword());
        return Result.ok();
    }

    /** 删除账号 */
    @DeleteMapping("/accounts/{id}")
    @RequirePermission("user:edit")
    public Result<Void> delete(@PathVariable Long id,
                               @RequestAttribute("currentUserId") Long currentUserId) {
        adminAccountService.delete(id, currentUserId);
        return Result.ok();
    }

    /** 业务校验失败：统一按现有响应风格返回 code=400，避免落到全局 500 */
    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> handleIllegalArgument(IllegalArgumentException e) {
        return Result.error(400, e.getMessage());
    }
}
