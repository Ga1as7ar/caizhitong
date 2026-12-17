package com.caizhitong.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;

/**
 * 统一响应包装: {"code":0,"message":"ok","data":...,"traceId":"..."}。
 * code = 0 表示成功, 其它取值见 {@link com.caizhitong.common.exception.ErrorCode}。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record R<T>(int code, String message, T data, String traceId) {

    public static <T> R<T> ok(T data) {
        return new R<>(0, "ok", data, MDC.get("traceId"));
    }

    public static <T> R<T> ok() {
        return ok(null);
    }

    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null, MDC.get("traceId"));
    }

    public static <T> R<T> fail(int code, String message, T data) {
        return new R<>(code, message, data, MDC.get("traceId"));
    }
}
