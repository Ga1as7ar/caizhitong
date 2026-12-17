package com.caizhitong.module.auth.controller;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.module.auth.dto.AuthDtos.ChangePasswordReq;
import com.caizhitong.module.auth.dto.AuthDtos.LoginReq;
import com.caizhitong.module.auth.dto.AuthDtos.PreferencesReq;
import com.caizhitong.module.auth.dto.AuthDtos.RefreshReq;
import com.caizhitong.module.auth.dto.AuthDtos.TokenVO;
import com.caizhitong.module.auth.service.AuthService;
import com.caizhitong.module.user.dto.UserVO;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 认证与当前用户(docs/API.md §1)。 */
@Tag(name = "认证")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    @Operation(summary = "用户名密码登录(连续失败 5 次锁定 10 分钟; LDAP 开启时先走 LDAP)")
    @PostMapping("/login")
    @AuditLog(module = "AUTH", action = "LOGIN", recordArgs = false)
    public R<TokenVO> login(@Valid @RequestBody LoginReq req, HttpServletRequest request) {
        return R.ok(authService.login(req, WebUtils.clientIp(request)));
    }

    @Operation(summary = "游客登录(只读)")
    @PostMapping("/guest")
    public R<TokenVO> guest() {
        return R.ok(authService.guest());
    }

    @Operation(summary = "刷新令牌")
    @PostMapping("/refresh")
    public R<TokenVO> refresh(@Valid @RequestBody RefreshReq req) {
        return R.ok(authService.refresh(req.refreshToken()));
    }

    @Operation(summary = "登出: 使当前用户全部 token 失效")
    @PostMapping("/logout")
    @PreAuthorize("isAuthenticated()")
    @AuditLog(module = "AUTH", action = "LOGOUT", recordArgs = false)
    public R<Void> logout() {
        authService.logout(SecurityUtils.currentUser());
        return R.ok();
    }

    @Operation(summary = "当前用户信息(含权限点)")
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public R<UserVO> me() {
        return R.ok(authService.me(SecurityUtils.currentUser()));
    }

    @Operation(summary = "修改本人密码(成功后旧 token 失效, 返回新令牌)")
    @PutMapping("/password")
    @PreAuthorize("isAuthenticated()")
    @AuditLog(module = "AUTH", action = "CHANGE_PASSWORD", recordArgs = false)
    public R<TokenVO> changePassword(@Valid @RequestBody ChangePasswordReq req) {
        return R.ok(authService.changePassword(SecurityUtils.currentUser(), req));
    }

    @Operation(summary = "更新个人偏好(新手模式)")
    @PutMapping("/preferences")
    @PreAuthorize("isAuthenticated()")
    public R<UserVO> preferences(@Valid @RequestBody PreferencesReq req) {
        return R.ok(authService.updatePreferences(SecurityUtils.currentUser(), req.noviceMode()));
    }
}
