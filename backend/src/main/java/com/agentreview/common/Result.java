package com.agentreview.common;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 统一响应体。
 *
 * @param code    0 表示成功，非 0 表示失败
 * @param message 面向用户的提示，不含敏感信息、SQL 与堆栈
 * @param data    业务数据
 * @param traceId 链路标识，仅失败时返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Result<T>(int code, String message, T data, String traceId) {

    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), data, null);
    }

    public static Result<Void> ok() {
        return new Result<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), null, null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String message, String traceId) {
        return new Result<>(errorCode.getCode(), message == null ? errorCode.getMessage() : message, null, traceId);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String traceId) {
        return fail(errorCode, null, traceId);
    }

    /** 内部判断用，不序列化到响应体（接口契约只含 code/message/data/traceId）。 */
    @JsonIgnore
    public boolean isSuccess() {
        return code == ErrorCode.SUCCESS.getCode();
    }
}
