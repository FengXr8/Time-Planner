package com.timeplanner.annotation;

import java.lang.annotation.*;

/**
 * 标注在接口方法上：访问该接口需要指定权限，由 PermissionInterceptor 校验
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

    /** 权限代码，如 user:list */
    String value();
}
