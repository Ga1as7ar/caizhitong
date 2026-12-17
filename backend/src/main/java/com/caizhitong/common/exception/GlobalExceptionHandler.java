package com.caizhitong.common.exception;

import com.caizhitong.common.api.R;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/** 全局异常处理: 所有异常都转换为统一 R 结构, 不向前端泄漏堆栈。 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<R<Object>> handleBiz(BizException e) {
        ErrorCode ec = e.getErrorCode();
        if (ec.getStatus().is5xxServerError()) {
            log.error("业务异常: {}", e.getMessage(), e);
        } else {
            log.debug("业务异常: {} {}", ec, e.getMessage());
        }
        return ResponseEntity.status(ec.getStatus()).body(R.fail(ec.getCode(), e.getMessage(), e.getData()));
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<R<Object>> handleBind(BindException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return build(ErrorCode.VALIDATION_FAILED, msg.isEmpty() ? ErrorCode.VALIDATION_FAILED.getDefaultMessage() : msg);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<R<Object>> handleConstraint(ConstraintViolationException e) {
        String msg = e.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .collect(Collectors.joining("; "));
        return build(ErrorCode.VALIDATION_FAILED, msg);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, IllegalArgumentException.class})
    public ResponseEntity<R<Object>> handleBadRequest(Exception e) {
        return build(ErrorCode.BAD_REQUEST, ErrorCode.BAD_REQUEST.getDefaultMessage() + ": " + shorten(e.getMessage()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<R<Object>> handleMethod(HttpRequestMethodNotSupportedException e) {
        return build(ErrorCode.BAD_REQUEST, "不支持的请求方法: " + e.getMethod());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<R<Object>> handleNoResource(NoResourceFoundException e) {
        return build(ErrorCode.NOT_FOUND, "接口不存在: /" + e.getResourcePath());
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<R<Object>> handleDenied(Exception e) {
        return build(ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN.getDefaultMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<R<Object>> handleDuplicate(DuplicateKeyException e) {
        log.debug("唯一约束冲突", e);
        return build(ErrorCode.DUPLICATE, "数据重复(编码/名称已存在)");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<R<Object>> handleOptimistic(OptimisticLockingFailureException e) {
        return build(ErrorCode.CONFLICT, ErrorCode.CONFLICT.getDefaultMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<R<Object>> handleUpload(MaxUploadSizeExceededException e) {
        return build(ErrorCode.FILE_TOO_LARGE, ErrorCode.FILE_TOO_LARGE.getDefaultMessage());
    }

    /** 数据库连接池耗尽/连接超时: 返回 503(可重试), 前端与 PWA 离线队列据此自动重试, 而非当作业务失败。 */
    @ExceptionHandler({org.springframework.jdbc.CannotGetJdbcConnectionException.class,
            org.springframework.transaction.CannotCreateTransactionException.class})
    public ResponseEntity<R<Object>> handleDbBusy(Exception e) {
        log.warn("数据库连接繁忙: {}", e.getMessage());
        return build(ErrorCode.SERVICE_BUSY, ErrorCode.SERVICE_BUSY.getDefaultMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<R<Object>> handleOther(Exception e) {
        // MyBatis 会把取连接失败包装为 MyBatisSystemException, 沿原因链识别后同样返回 503
        for (Throwable c = e.getCause(); c != null && c != c.getCause(); c = c.getCause()) {
            if (c instanceof org.springframework.jdbc.CannotGetJdbcConnectionException
                    || c instanceof java.sql.SQLTransientConnectionException) {
                return handleDbBusy(e);
            }
        }
        log.error("未处理异常", e);
        return build(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getDefaultMessage());
    }

    private static ResponseEntity<R<Object>> build(ErrorCode ec, String msg) {
        return ResponseEntity.status(ec.getStatus()).body(R.fail(ec.getCode(), msg));
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
