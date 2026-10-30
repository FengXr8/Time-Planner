package com.timeplanner.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 新增账号请求（管理员）
 */
@Data
public class AdminCreateAccountRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 50, message = "用户名长度 3~50")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 50, message = "密码长度 6~50")
    private String password;

    /** 选填，为空时回退为用户名 */
    private String nickname;

    /** 角色代码列表；为空时默认分配 ROLE_USER */
    private List<String> roleCodes;
}
