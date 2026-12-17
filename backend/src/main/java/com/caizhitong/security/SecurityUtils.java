package com.caizhitong.security;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** 获取当前登录用户的静态工具。 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<LoginUser> currentUserOptional() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser u) {
            return Optional.of(u);
        }
        return Optional.empty();
    }

    /** 当前用户, 未登录抛 401。 */
    public static LoginUser currentUser() {
        return currentUserOptional().orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED));
    }

    public static Long currentUserId() {
        return currentUser().id();
    }

    /** 要求当前用户具备任一角色, 否则 403。ADMIN 始终通过。 */
    public static LoginUser requireRole(Role... roles) {
        LoginUser u = currentUser();
        if (u.isAdmin() || u.hasRole(roles)) {
            return u;
        }
        throw new BizException(ErrorCode.FORBIDDEN);
    }
}
