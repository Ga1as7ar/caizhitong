package com.caizhitong.module.user.dto;

import com.caizhitong.common.api.PageQuery;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 用户管理 DTO(docs/API.md §2)。 */
public final class UserDtos {
    private UserDtos() {
    }

    /** 角色取值校验正则。 */
    public static final String ROLE_REGEX = "GUEST|STUDENT|LAB_ADMIN|TEACHER|PURCHASER|ADMIN";
    /** 用户名: 字母开头, 字母数字及 . _ - , 3~64 位。 */
    public static final String USERNAME_REGEX = "^[A-Za-z0-9][A-Za-z0-9._@-]{2,63}$";

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class UserQuery extends PageQuery {
        private String keyword;
        @Pattern(regexp = ROLE_REGEX, message = "角色取值无效")
        private String role;
        private Boolean enabled;
    }

    public record UserCreateReq(
            @NotBlank(message = "用户名不能为空") @Pattern(regexp = USERNAME_REGEX, message = "用户名需 3~64 位字母/数字/._@-") String username,
            @NotBlank(message = "密码不能为空") @Size(max = 64) String password,
            @NotBlank(message = "姓名不能为空") @Size(max = 64) String name,
            @NotBlank(message = "角色不能为空") @Pattern(regexp = ROLE_REGEX, message = "角色取值无效") String role,
            @Email(message = "邮箱格式错误") @Size(max = 128) String email,
            @Size(max = 32) String phone,
            @Size(max = 128) String dept,
            @Size(max = 32) String studentNo,
            @DecimalMin(value = "0", message = "限额不能为负") @Digits(integer = 12, fraction = 2) BigDecimal monthlyQuota) {
        @Override
        public String toString() {
            return "UserCreateReq[username=" + username + ", role=" + role + "]";
        }
    }

    /** 所有字段可选, 为 null 表示不修改。 */
    public record UserUpdateReq(
            @Size(min = 1, max = 64) String name,
            @Pattern(regexp = ROLE_REGEX, message = "角色取值无效") String role,
            @Email(message = "邮箱格式错误") @Size(max = 128) String email,
            @Size(max = 32) String phone,
            @Size(max = 128) String dept,
            @Size(max = 32) String studentNo,
            @DecimalMin(value = "0", message = "限额不能为负") @Digits(integer = 12, fraction = 2) BigDecimal monthlyQuota,
            Boolean enabled) {
    }

    public record ResetPasswordReq(@NotBlank(message = "新密码不能为空") @Size(max = 64) String newPassword) {
        @Override
        public String toString() {
            return "ResetPasswordReq[***]";
        }
    }

    public record UserOption(Long id, String name, String username, String role) {
    }
}
