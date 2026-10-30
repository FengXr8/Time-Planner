package com.timeplanner.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 密码编码器。
 * 说明：CP-1 阶段未引入完整 Spring Security 过滤链，仅使用 BCrypt 做密码哈希；
 * 后续模块（统一鉴权拦截器）迭代时再决定是否升级为完整 Security 过滤链。
 */
@Configuration
public class CryptoConfig {

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
