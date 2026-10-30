package com.timeplanner.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.dto.UserAccountVO;
import com.timeplanner.entity.User;
import com.timeplanner.mapper.UserMapper;
import com.timeplanner.service.RbacService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员接口：账号管理（FR-A3）
 * 权限校验由 PermissionInterceptor 依据 @RequirePermission 完成
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserMapper userMapper;
    private final RbacService rbacService;

    public AdminController(UserMapper userMapper, RbacService rbacService) {
        this.userMapper = userMapper;
        this.rbacService = rbacService;
    }

    /** 查看已注册账号列表 */
    @GetMapping("/users")
    @RequirePermission("user:list")
    public Result<List<UserAccountVO>> listUsers() {
        List<User> users = userMapper.selectList(new QueryWrapper<User>().orderByAsc("id"));
        List<UserAccountVO> list = users.stream().map(user -> {
            UserAccountVO vo = new UserAccountVO();
            vo.setId(user.getId());
            vo.setUsername(user.getUsername());
            vo.setNickname(user.getNickname());
            vo.setCreatedAt(user.getCreatedAt());
            vo.setRoles(rbacService.getRoleCodes(user.getId()));
            return vo;
        }).toList();
        return Result.ok(list);
    }
}
