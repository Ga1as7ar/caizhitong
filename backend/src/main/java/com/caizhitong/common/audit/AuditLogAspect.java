package com.caizhitong.common.audit;

import com.caizhitong.common.config.JsonbTypeHandler;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.SecurityUtils;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

/** 拦截 {@link AuditLog} 注解方法并记录审计日志。 */
@Aspect
@Component
@RequiredArgsConstructor
public class AuditLogAspect {
    private final AuditService auditService;

    @Around("@annotation(audit)")
    public Object around(ProceedingJoinPoint pjp, AuditLog audit) throws Throwable {
        long start = System.nanoTime();
        LoginUser user = SecurityUtils.currentUserOptional().orElse(null);
        Throwable error = null;
        Object result = null;
        try {
            result = pjp.proceed();
            return result;
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            AuditRecord r = new AuditRecord();
            LoginUser after = user != null ? user : SecurityUtils.currentUserOptional().orElse(null);
            if (after != null) {
                r.setUserId(after.id());
                r.setUsername(after.username());
            }
            r.setModule(audit.module());
            r.setAction(audit.action());
            r.setTarget(((MethodSignature) pjp.getSignature()).getMethod().getName());
            r.setSuccess(error == null);
            if (error != null) {
                String m = error.getMessage();
                r.setErrorMsg(m == null ? error.getClass().getSimpleName() : (m.length() > 500 ? m.substring(0, 500) : m));
            }
            r.setCostMs((int) ((System.nanoTime() - start) / 1_000_000));
            if (audit.recordArgs()) {
                r.setDetail(argsToJson(pjp));
            }
            var attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes sra) {
                HttpServletRequest req = sra.getRequest();
                r.setIp(WebUtils.clientIp(req));
                String ua = req.getHeader("User-Agent");
                r.setUserAgent(ua == null ? null : (ua.length() > 250 ? ua.substring(0, 250) : ua));
                if (r.getDetail() instanceof ObjectNode on) {
                    on.put("uri", req.getMethod() + " " + req.getRequestURI());
                }
            }
            auditService.record(r);
        }
    }

    private static ObjectNode argsToJson(ProceedingJoinPoint pjp) {
        ObjectNode node = JsonbTypeHandler.MAPPER.createObjectNode();
        String[] names = ((MethodSignature) pjp.getSignature()).getParameterNames();
        Object[] args = pjp.getArgs();
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof ServletRequest || a instanceof ServletResponse) continue;
            String name = names != null && i < names.length ? names[i] : "arg" + i;
            if (a instanceof MultipartFile f) {
                node.put(name, "file:" + f.getOriginalFilename() + "(" + f.getSize() + "B)");
                continue;
            }
            try {
                node.set(name, JsonbTypeHandler.MAPPER.valueToTree(a));
            } catch (Exception e) {
                node.put(name, String.valueOf(a));
            }
        }
        return node;
    }
}
