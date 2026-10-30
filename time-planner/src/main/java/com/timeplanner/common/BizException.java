package com.timeplanner.common;

/**
 * 业务异常：携带业务错误码，用于参数校验、重叠冲突、越权等可预期错误
 * 与 Result.error(code, msg) 对应，HTTP 状态仍为 200，由前端按 code 分支处理
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
