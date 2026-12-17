package com.caizhitong.module.user.dto;

import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.security.Role;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** 用户视图(docs/API.md §1 UserVO)。permissions 仅 /auth/me 与登录返回时填充。 */
public record UserVO(Long id, String username, String name, String role, String roleLabel,
                     String email, String phone, String dept, String studentNo, BigDecimal monthlyQuota,
                     Boolean noviceMode, Boolean enabled, OffsetDateTime lastLoginAt, OffsetDateTime createdAt,
                     List<String> permissions) {

    public static UserVO from(SysUser u) {
        return from(u, null);
    }

    public static UserVO from(SysUser u, List<String> permissions) {
        return new UserVO(u.getId(), u.getUsername(), u.getName(), u.getRole(), roleLabel(u.getRole()),
                u.getEmail(), u.getPhone(), u.getDept(), u.getStudentNo(), u.getMonthlyQuota(),
                u.getNoviceMode(), u.getEnabled(), u.getLastLoginAt(), u.getCreatedAt(), permissions);
    }

    private static String roleLabel(String role) {
        try {
            return Role.valueOf(role).label();
        } catch (RuntimeException e) {
            return role;
        }
    }
}
