package com.timeplanner.admin.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 编辑账号请求（管理员）：昵称 + 角色
 */
@Data
public class AdminUpdateAccountRequest {

    @Size(max = 50, message = "昵称长度不超过 50")
    private String nickname;

    /** 至少保留一个角色，避免账号失去全部权限 */
    @NotEmpty(message = "至少选择一个角色")
    private List<String> roleCodes;
}
