package com.timeplanner.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.common.Result;
import com.timeplanner.dto.LoginRequest;
import com.timeplanner.dto.LoginVO;
import com.timeplanner.dto.RegisterRequest;
import com.timeplanner.entity.User;
import com.timeplanner.mapper.UserMapper;
import com.timeplanner.service.RbacService;
import com.timeplanner.util.JwtUtil;
import jakarta.validation.Valid;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

/**
 * 认证接口：注册 / 登录（FR-A1，CP-1 检查点核心）
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserMapper userMapper;
    private final BCryptPasswordEncoder encoder;
    private final JwtUtil jwtUtil;
    private final RbacService rbacService;

    public AuthController(UserMapper userMapper, BCryptPasswordEncoder encoder, JwtUtil jwtUtil, RbacService rbacService) {
        this.userMapper = userMapper;
        this.encoder = encoder;
        this.jwtUtil = jwtUtil;
        this.rbacService = rbacService;
    }

    /** 健康检查：第一个跑通的接口 */
    @GetMapping("/ping")
    public Result<String> ping() {
        return Result.ok("pong, time-planner is alive");
    }

    @PostMapping("/register")
    public Result<Void> register(@Valid @RequestBody RegisterRequest req) {
        // 两次密码一致性（后端兜底校验，前端已先行校验）
        if (!req.getPassword().equals(req.getConfirmPassword())) {
            return Result.error(1003, "两次输入的密码不一致");
        }
        // 用户名即登录账号，需全表唯一
        Long nameCount = userMapper.selectCount(new QueryWrapper<User>().eq("username", req.getUsername()));
        if (nameCount > 0) {
            return Result.error(1004, "该用户名已被使用，请换一个");
        }
        User user = new User();
        user.setUsername(req.getUsername());
        user.setPassword(encoder.encode(req.getPassword()));   // BCrypt 加盐哈希，不存明文
        // 昵称未填（null 或空白）时回退为用户名，避免前端显示空白
        user.setNickname(req.getNickname() == null || req.getNickname().isBlank()
                ? req.getUsername() : req.getNickname());
        userMapper.insert(user);
        // 新注册账号默认绑定普通用户角色
        rbacService.assignRole(user.getId(), RbacService.ROLE_USER);
        return Result.ok();
    }

    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest req) {
        // 登录账号兼容两种口径：用户名或邮箱
        String account = req.getUsername();
        // 先查用户名精确命中，再查邮箱，避免"某用户的用户名恰为他人邮箱"时 selectOne 报错
        User user = userMapper.selectOne(new QueryWrapper<User>().eq("username", account));
        if (user == null) {
            user = userMapper.selectOne(new QueryWrapper<User>().eq("email", account));
        }
        if (user == null || !encoder.matches(req.getPassword(), user.getPassword())) {
            return Result.error(1002, "账号或密码错误");
        }
        LoginVO vo = new LoginVO();
        vo.setToken(jwtUtil.issue(user.getId()));
        vo.setUserId(user.getId());
        vo.setNickname(user.getNickname() == null || user.getNickname().isBlank()
                ? user.getUsername() : user.getNickname());
        vo.setRoles(rbacService.getRoleCodes(user.getId()));
        vo.setPermissions(rbacService.getPermissionCodes(user.getId()));
        return Result.ok(vo);
    }

    /**
     * 当前登录用户信息（含角色与权限）
     * 用途：老 token（签发于 RBAC 上线前）登录后权限为空，前端调用此接口补全，
     *      无需强制用户退出重登。认证接口不经过权限拦截器，故此处自行校验 token。
     */
    @GetMapping("/me")
    public Result<LoginVO> me(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return Result.error(401, "未登录");
        }
        String token = authorization.substring(7);
        Long userId;
        try {
            userId = jwtUtil.parse(token);
        } catch (Exception e) {
            return Result.error(401, "登录已过期，请重新登录");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.error(401, "用户不存在");
        }
        LoginVO vo = new LoginVO();
        vo.setToken(token);
        vo.setUserId(user.getId());
        vo.setNickname(user.getNickname() == null || user.getNickname().isBlank()
                ? user.getUsername() : user.getNickname());
        vo.setRoles(rbacService.getRoleCodes(user.getId()));
        vo.setPermissions(rbacService.getPermissionCodes(user.getId()));
        return Result.ok(vo);
    }
}
