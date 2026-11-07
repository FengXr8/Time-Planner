package com.timeplanner.plan.chat;

import com.timeplanner.common.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 对话层异常 → 真实 HTTP 状态码（统一响应体仍是 Result）。
 * HIGHEST_PRECEDENCE 保证优先于 GlobalExceptionHandler 的兜底 Handler。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ChatExceptionAdvice {

    private static final Logger log = LoggerFactory.getLogger(ChatExceptionAdvice.class);

    @ExceptionHandler(ChatApiException.class)
    public ResponseEntity<Result<Object>> handle(ChatApiException e) {
        if (e.getStatus() >= 500) {
            log.error("[PlanChat] {} {}", e.getStatus(), e.getMessage(), e);
        } else {
            log.debug("[PlanChat] {} {}", e.getStatus(), e.getMessage());
        }
        return ResponseEntity.status(e.getStatus())
                .body(new Result<>(e.getStatus(), e.getMessage(), e.getData()));
    }
}
