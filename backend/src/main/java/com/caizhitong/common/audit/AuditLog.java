package com.caizhitong.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在 Controller 写操作方法上, 由 {@link AuditLogAspect} 异步记录审计日志(谁/何时/做了什么/结果/耗时)。
 * 示例: {@code @AuditLog(module = "STOCK", action = "OUTBOUND")}
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AuditLog {
    /** 模块: AUTH / USER / CATEGORY / ITEM / STOCK / REPORT / ALERT / PURCHASE / FILE / SYSTEM */
    String module();

    /** 动作: CREATE / UPDATE / DELETE / INBOUND / OUTBOUND / RETURN / SCRAP / APPROVE / EXPORT / LOGIN ... */
    String action();

    /** 是否记录请求参数(敏感接口如登录/改密应设为 false) */
    boolean recordArgs() default true;
}
