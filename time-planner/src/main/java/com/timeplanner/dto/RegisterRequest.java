package com.timeplanner.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求（与 user 表注册项对应）
 * <p>
 * 注册卡片收集「用户名 / 昵称 / 密码 / 确认密码」四项：
 * 用户名必填（登录账号，全表唯一）；昵称选填（缺省回退为用户名）。
 */
@Data
public class RegisterRequest {

    /** 用户名（必填，登录账号，全表唯一） */
    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过 50")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 50, message = "密码长度 6~50")
    private String password;

    /** 确认密码（仅用于一致性校验，不落库） */
    @NotBlank(message = "确认密码不能为空")
    private String confirmPassword;

    /** 昵称（选填，缺省回退为用户名，避免前端显示空白） */
    @Size(max = 50, message = "昵称长度不能超过 50")
    private String nickname;
}
