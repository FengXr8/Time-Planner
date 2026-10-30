package com.timeplanner.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 账号列表视图：不含密码哈希（BCrypt 永不对外返回）
 */
@Data
public class UserAccountVO {

    private Long id;
    private String username;
    private String nickname;
    private LocalDateTime createdAt;
    private List<String> roles;
}
