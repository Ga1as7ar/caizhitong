package com.caizhitong.security;

/**
 * 当前登录用户主体(从 JWT 解析, 不查库)。放入 SecurityContext 的 principal。
 */
public record LoginUser(Long id, String username, String name, Role role) {

    public boolean hasRole(Role... roles) {
        for (Role r : roles) {
            if (r == role) return true;
        }
        return false;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
