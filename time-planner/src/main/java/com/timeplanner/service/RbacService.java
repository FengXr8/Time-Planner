package com.timeplanner.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.entity.Permission;
import com.timeplanner.entity.Role;
import com.timeplanner.entity.RolePermission;
import com.timeplanner.entity.UserRole;
import com.timeplanner.mapper.PermissionMapper;
import com.timeplanner.mapper.RoleMapper;
import com.timeplanner.mapper.RolePermissionMapper;
import com.timeplanner.mapper.UserRoleMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * RBAC 查询与授权服务：用户 → 角色 → 权限
 */
@Service
public class RbacService {

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_USER = "ROLE_USER";

    private final UserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final RolePermissionMapper rolePermissionMapper;
    private final PermissionMapper permissionMapper;

    public RbacService(UserRoleMapper userRoleMapper,
                       RoleMapper roleMapper,
                       RolePermissionMapper rolePermissionMapper,
                       PermissionMapper permissionMapper) {
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.rolePermissionMapper = rolePermissionMapper;
        this.permissionMapper = permissionMapper;
    }

    /** 用户持有的角色 ID */
    public List<Long> getRoleIds(Long userId) {
        return userRoleMapper.selectList(new QueryWrapper<UserRole>().eq("user_id", userId))
                .stream().map(UserRole::getRoleId).toList();
    }

    /** 用户持有的角色代码，如 [ROLE_USER, ROLE_ADMIN] */
    public List<String> getRoleCodes(Long userId) {
        List<Long> roleIds = getRoleIds(userId);
        if (roleIds.isEmpty()) {
            return List.of();
        }
        return roleMapper.selectList(new QueryWrapper<Role>().in("id", roleIds))
                .stream().map(Role::getCode).toList();
    }

    /** 用户持有的权限代码，如 [user:list] */
    public List<String> getPermissionCodes(Long userId) {
        List<Long> roleIds = getRoleIds(userId);
        if (roleIds.isEmpty()) {
            return List.of();
        }
        List<Long> permissionIds = rolePermissionMapper
                .selectList(new QueryWrapper<RolePermission>().in("role_id", roleIds))
                .stream().map(RolePermission::getPermissionId).distinct().toList();
        if (permissionIds.isEmpty()) {
            return List.of();
        }
        return permissionMapper.selectList(new QueryWrapper<Permission>().in("id", permissionIds))
                .stream().map(Permission::getCode).distinct().toList();
    }

    /** 是否拥有指定权限 */
    public boolean hasPermission(Long userId, String permissionCode) {
        return getPermissionCodes(userId).contains(permissionCode);
    }

    /** 绑定角色（已绑定则跳过，保证幂等） */
    public void assignRole(Long userId, String roleCode) {
        Role role = roleMapper.selectOne(new QueryWrapper<Role>().eq("code", roleCode));
        if (role == null) {
            return;
        }
        Long exists = userRoleMapper.selectCount(new QueryWrapper<UserRole>()
                .eq("user_id", userId).eq("role_id", role.getId()));
        if (exists != null && exists > 0) {
            return;
        }
        UserRole userRole = new UserRole();
        userRole.setUserId(userId);
        userRole.setRoleId(role.getId());
        userRoleMapper.insert(userRole);
    }
}
