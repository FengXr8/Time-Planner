package com.timeplanner.plan.replan;

import com.timeplanner.common.Result;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ReplanExceptionAdvice {

    @ExceptionHandler(ReplanApiException.class)
    public ResponseEntity<Result<Object>> handle(ReplanApiException e) {
        return ResponseEntity.status(e.getStatus())
                .body(new Result<>(e.getStatus(), e.getMessage(), null));
    }
}
