package com.timeplanner.dto;

import lombok.Data;

import java.util.List;

/**
 * 登录响应：token + 用户信息 + 角色/权限（供前端按权限渲染菜单）
 */
@Data
public class LoginVO {

    private String token;
    private Long userId;
    private String nickname;
    private List<String> roles;
    private List<String> permissions;
}
