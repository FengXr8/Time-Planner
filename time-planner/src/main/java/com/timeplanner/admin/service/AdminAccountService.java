package com.timeplanner.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.admin.dto.AdminCreateAccountRequest;
import com.timeplanner.admin.dto.AdminUpdateAccountRequest;
import com.timeplanner.entity.Role;
import com.timeplanner.entity.User;
import com.timeplanner.entity.UserRole;
import com.timeplanner.mapper.RoleMapper;
import com.timeplanner.mapper.UserMapper;
import com.timeplanner.mapper.UserRoleMapper;
import com.timeplanner.service.RbacService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理员账号维护：新增账号、编辑角色、重置密码
 * 说明：只复用既有 Mapper 与 BCrypt Bean，不改动 RbacService 等已验收资产。
 */
@Service
public class AdminAccountService {

    private final UserMapper userMapper;
    private final UserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final BCryptPasswordEncoder encoder;

    public AdminAccountService(UserMapper userMapper,
                               UserRoleMapper userRoleMapper,
                               RoleMapper roleMapper,
                               BCryptPasswordEncoder encoder) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.encoder = encoder;
    }

    /** 可选角色列表 */
    public List<Role> listRoles() {
        return roleMapper.selectList(new QueryWrapper<Role>().orderByAsc("id"));
    }

    /** 新增账号：用户名唯一 + BCrypt 密码 + 绑定角色 */
    @Transactional
    public Long create(AdminCreateAccountRequest req) {
        String username = req.getUsername().trim();
        Long exists = userMapper.selectCount(new QueryWrapper<User>().eq("username", username));
        if (exists != null && exists > 0) {
            throw new IllegalArgumentException("用户名已被占用");
        }
        List<String> roleCodes = normalizeRoles(req.getRoleCodes());

        User user = new User();
        user.setUsername(username);
        user.setPassword(encoder.encode(req.getPassword()));
        user.setNickname(req.getNickname() == null || req.getNickname().isBlank()
                ? username : req.getNickname().trim());
        userMapper.insert(user);

        bindRoles(user.getId(), roleCodes);
        return user.getId();
    }

    /** 编辑账号：昵称 + 角色（先删后插，保证与界面勾选一致） */
    @Transactional
    public void update(Long id, Long currentUserId, AdminUpdateAccountRequest req) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new IllegalArgumentException("账号不存在");
        }
        List<String> roleCodes = normalizeRoles(req.getRoleCodes());
        // 防呆：不允许把自己从管理员降级，避免失去后台入口
        if (id.equals(currentUserId) && !roleCodes.contains(RbacService.ROLE_ADMIN)) {
            throw new IllegalArgumentException("不能移除自己的管理员角色");
        }

        if (req.getNickname() != null && !req.getNickname().isBlank()) {
            user.setNickname(req.getNickname().trim());
        }
        userMapper.updateById(user);

        userRoleMapper.delete(new QueryWrapper<UserRole>().eq("user_id", id));
        bindRoles(id, roleCodes);
    }

    /** 重置密码 */
    public void resetPassword(Long id, String password) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new IllegalArgumentException("账号不存在");
        }
        user.setPassword(encoder.encode(password));
        userMapper.updateById(user);
    }

    /** 删除账号：先删角色绑定再删用户，防呆不允许删除当前登录账号 */
    @Transactional
    public void delete(Long id, Long currentUserId) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new IllegalArgumentException("账号不存在");
        }
        if (id.equals(currentUserId)) {
            throw new IllegalArgumentException("不能删除当前登录账号");
        }
        userRoleMapper.delete(new QueryWrapper<UserRole>().eq("user_id", id));
        userMapper.deleteById(id);
    }

    private void bindRoles(Long userId, List<String> roleCodes) {
        List<Role> roles = roleMapper.selectList(new QueryWrapper<Role>().in("code", roleCodes));
        for (Role role : roles) {
            UserRole userRole = new UserRole();
            userRole.setUserId(userId);
            userRole.setRoleId(role.getId());
            userRoleMapper.insert(userRole);
        }
    }

    /** 角色代码归一化：去空去重、校验存在性、空值默认普通用户 */
    private List<String> normalizeRoles(List<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return List.of(RbacService.ROLE_USER);
        }
        List<String> codes = new ArrayList<>(roleCodes.stream()
                .filter(code -> code != null && !code.isBlank())
                .distinct()
                .toList());
        if (codes.isEmpty()) {
            return List.of(RbacService.ROLE_USER);
        }
        Long count = roleMapper.selectCount(new QueryWrapper<Role>().in("code", codes));
        if (count == null || count.intValue() != codes.size()) {
            throw new IllegalArgumentException("包含不存在的角色");
        }
        return codes;
    }
}
