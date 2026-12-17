package com.caizhitong.module.auth.dto;

import com.caizhitong.module.user.dto.UserVO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 认证模块请求/响应 DTO(docs/API.md §1)。 */
public final class AuthDtos {
    private AuthDtos() {
    }

    public record LoginReq(
            @NotBlank(message = "请输入用户名") @Size(max = 64) String username,
            @NotBlank(message = "请输入密码") @Size(max = 128) String password) {
        @Override
        public String toString() {
            // 防止密码被意外打印到日志
            return "LoginReq[username=" + username + "]";
        }
    }

    public record RefreshReq(@NotBlank(message = "refreshToken 不能为空") String refreshToken) {
    }

    public record ChangePasswordReq(
            @NotBlank(message = "请输入原密码") @Size(max = 128) String oldPassword,
            @NotBlank(message = "请输入新密码") @Size(max = 128) String newPassword) {
        @Override
        public String toString() {
            return "ChangePasswordReq[***]";
        }
    }

    public record PreferencesReq(@NotNull(message = "noviceMode 不能为空") Boolean noviceMode) {
    }

    /** 登录/刷新返回的令牌。expiresIn 为 accessToken 有效期(秒)。 */
    public record TokenVO(String accessToken, String refreshToken, long expiresIn, UserVO user) {
    }
}
