package com.caizhitong.common.exception;

import lombok.Getter;

/** 业务异常。抛出后由 {@link GlobalExceptionHandler} 统一转换为 R 响应。 */
@Getter
public class BizException extends RuntimeException {
    private final ErrorCode errorCode;
    private final transient Object data;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getDefaultMessage(), null);
    }

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public BizException(ErrorCode errorCode, String message, Object data) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
    }

    public static BizException notFound(String what) {
        return new BizException(ErrorCode.NOT_FOUND, what + "不存在");
    }

    public static BizException badRequest(String message) {
        return new BizException(ErrorCode.BAD_REQUEST, message);
    }

    /** 断言工具: 条件不成立时抛出。 */
    public static void check(boolean condition, ErrorCode code, String message) {
        if (!condition) {
            throw new BizException(code, message);
        }
    }
}
