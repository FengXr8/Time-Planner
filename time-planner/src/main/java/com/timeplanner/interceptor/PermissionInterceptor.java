package com.timeplanner.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.service.RbacService;
import com.timeplanner.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 权限中间件：校验 @RequirePermission 标注的接口
 * 未登录 401 / 无权限 403，均以统一响应体返回，不抛异常
 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final RbacService rbacService;
    private final ObjectMapper objectMapper;

    public PermissionInterceptor(JwtUtil jwtUtil, RbacService rbacService, ObjectMapper objectMapper) {
        this.jwtUtil = jwtUtil;
        this.rbacService = rbacService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        // 所有业务接口一律要求登录（认证接口 /api/auth/** 已在 WebConfig 排除）
        String token = resolveToken(request);
        if (token == null) {
            writeJson(response, 401, Result.error(401, "未登录或 token 缺失"));
            return false;
        }

        Long userId;
        try {
            userId = jwtUtil.parse(token);
        } catch (Exception e) {
            writeJson(response, 401, Result.error(401, "登录已过期，请重新登录"));
            return false;
        }

        // 供 Controller 做数据归属校验：用户身份只认 JWT，不信任前端传入的 ID
        request.setAttribute("currentUserId", userId);

        // 标注了 @RequirePermission 的接口再校验权限
        RequirePermission annotation = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (annotation != null && !rbacService.hasPermission(userId, annotation.value())) {
            writeJson(response, 403, Result.error(403, "无访问权限，需要权限：" + annotation.value()));
            return false;
        }

        return true;
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }

    private void writeJson(HttpServletResponse response, int httpStatus, Result<?> result) throws Exception {
        response.setStatus(httpStatus);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(result));
    }
}
