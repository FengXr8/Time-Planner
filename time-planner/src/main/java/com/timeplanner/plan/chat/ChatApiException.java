package com.timeplanner.plan.chat;

/**
 * 对话层专用异常：需要真实 HTTP 状态码（409 / 404 / 400）
 *
 * 为什么不用 BizException：既有 GlobalExceptionHandler 把业务异常统一包成 HTTP 200 + body.code，
 * 而前端 useChatSession 是按 error.response.status 判 409（CAS 冲突）与 404（重绘/新建）的，
 * 因此这里单独走一个 advice 返回真实状态码，并携带快照 data 供前端就地重绘。
 */
public class ChatApiException extends RuntimeException {

    private final int status;
    private final transient Object data;

    public ChatApiException(int status, String message) {
        this(status, message, null);
    }

    public ChatApiException(int status, String message, Object data) {
        super(message);
        this.status = status;
        this.data = data;
    }

    public int getStatus() {
        return status;
    }

    public Object getData() {
        return data;
    }
}
