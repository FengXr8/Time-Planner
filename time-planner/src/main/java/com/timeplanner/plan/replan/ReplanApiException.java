package com.timeplanner.plan.replan;

/** 重排接口需要真实 HTTP 冲突状态，以便客户端重新加载预览。 */
public class ReplanApiException extends RuntimeException {

    private final int status;

    public ReplanApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
