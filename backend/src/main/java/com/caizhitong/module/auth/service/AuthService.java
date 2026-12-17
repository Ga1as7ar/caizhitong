package com.caizhitong.module.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.domain.mapper.SysUserMapper;
import com.caizhitong.module.auth.dto.AuthDtos.ChangePasswordReq;
import com.caizhitong.module.auth.dto.AuthDtos.LoginReq;
import com.caizhitong.module.auth.dto.AuthDtos.TokenVO;
import com.caizhitong.module.auth.ldap.LdapAuthenticator;
import com.caizhitong.module.auth.ldap.LdapAuthenticator.LdapUser;
import com.caizhitong.module.user.dto.UserVO;
import com.caizhitong.module.user.service.PasswordPolicy;
import com.caizhitong.module.user.service.TokenVersionService;
import com.caizhitong.security.CachedTokenVersionChecker;
import com.caizhitong.security.JwtTokenProvider;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 认证服务: 本地(BCrypt)/LDAP 登录、游客登录、令牌刷新、登出、改密、偏好设置。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {
    /** 用户不存在时也执行一次 BCrypt 比对, 使响应耗时一致, 防止用户名枚举(计时攻击)。 */
    private static final String DUMMY_HASH = "$2a$10$PzScdv87BgNqP0FfSQYRE.sx.p60Ploukx05gvvZMcTk/344SPmpO";

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final CachedTokenVersionChecker tokenVersionChecker;
    private final TokenVersionService tokenVersionService;
    private final LoginAttemptLimiter limiter;
    private final LdapAuthenticator ldapAuthenticator;
    private final GuestAccountService guestAccountService;

    // ------------------------------------------------------------------ 登录

    public TokenVO login(LoginReq req, String ip) {
        String username = req.username().trim();
        if (limiter.isLocked(username, ip)) {
            throw new BizException(ErrorCode.ACCOUNT_LOCKED,
                    "登录失败次数过多, 请 " + LoginAttemptLimiter.LOCK_DURATION.toMinutes() + " 分钟后再试");
        }
        SysUser user = authenticate(username, req.password());
        if (user == null) {
            int n = limiter.recordFailure(username, ip);
            if (n >= LoginAttemptLimiter.MAX_FAILURES) {
                throw new BizException(ErrorCode.ACCOUNT_LOCKED,
                        "连续登录失败 " + n + " 次, 账号已锁定 " + LoginAttemptLimiter.LOCK_DURATION.toMinutes() + " 分钟");
            }
            throw new BizException(ErrorCode.BAD_CREDENTIALS,
                    "用户名或密码错误, 还可尝试 " + limiter.remaining(n) + " 次");
        }
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        limiter.reset(username, ip);
        OffsetDateTime now = OffsetDateTime.now();
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .set(SysUser::getLastLoginAt, now).eq(SysUser::getId, user.getId()));
        user.setLastLoginAt(now);
        return issue(user, true);
    }

    /** 认证用户名/密码, 失败返回 null。LDAP 开启时先走 LDAP, LDAP 未通过再回退本地账号(如内置 admin)。 */
    private SysUser authenticate(String username, String password) {
        if (ldapAuthenticator.enabled()) {
            try {
                Optional<LdapUser> lu = ldapAuthenticator.authenticate(username, password);
                if (lu.isPresent()) {
                    return findOrCreateLdapUser(lu.get());
                }
            } catch (LdapAuthenticator.LdapUnavailableException e) {
                log.warn("LDAP 不可用, 回退本地认证: {}", e.getMessage());
            }
        }
        SysUser u = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        String hash = u == null ? null : u.getPasswordHash();
        if (hash == null || hash.isBlank()) {
            // 用户不存在, 或无本地密码(游客/纯 LDAP 用户)不可密码登录
            passwordEncoder.matches(password, DUMMY_HASH);
            return null;
        }
        return passwordEncoder.matches(password, hash) ? u : null;
    }

    /** LDAP 认证成功: 按 ldap_uid 或用户名关联本地用户, 不存在则自动创建 STUDENT 用户。 */
    private SysUser findOrCreateLdapUser(LdapUser lu) {
        SysUser u = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getLdapUid, lu.uid()));
        if (u == null) {
            u = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, lu.uid()));
            if (u != null && u.getLdapUid() == null) {
                userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                        .set(SysUser::getLdapUid, lu.uid()).eq(SysUser::getId, u.getId()));
            }
        }
        if (u != null) return u;
        SysUser n = new SysUser();
        n.setUsername(lu.uid());
        n.setLdapUid(lu.uid());
        n.setName(lu.name() == null || lu.name().isBlank() ? lu.uid() : lu.name());
        n.setEmail(lu.email());
        n.setRole(Role.STUDENT.name());
        n.setNoviceMode(true);
        n.setEnabled(true);
        n.setTokenVersion(0);
        try {
            userMapper.insert(n);
            log.info("LDAP 用户首次登录, 已自动创建本地账号: {}", lu.uid());
            return userMapper.selectById(n.getId());
        } catch (DuplicateKeyException e) {
            // 并发首次登录
            return userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getLdapUid, lu.uid()));
        }
    }

    public TokenVO guest() {
        SysUser g = guestAccountService.ensureGuest();
        if (!Boolean.TRUE.equals(g.getEnabled())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED, "游客访问已关闭");
        }
        return issue(g, true);
    }

    // ------------------------------------------------------------------ 令牌

    public TokenVO refresh(String refreshToken) {
        JwtTokenProvider.ParsedToken p = tokenProvider.parse(refreshToken, JwtTokenProvider.TYPE_REFRESH)
                .filter(t -> tokenVersionChecker.isValid(t.user().id(), t.tokenVersion()))
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "刷新令牌无效或已过期, 请重新登录"));
        SysUser u = userMapper.selectById(p.user().id());
        if (u == null || !Boolean.TRUE.equals(u.getEnabled())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "账号不可用, 请重新登录");
        }
        return issue(u, false);
    }

    /** 使当前用户所有 token 失效。游客为共享账号, 登出不影响其他游客。 */
    public void logout(LoginUser user) {
        if (user.role() == Role.GUEST) return;
        tokenVersionService.bump(user.id());
    }

    // ------------------------------------------------------------------ 当前用户

    public UserVO me(LoginUser login) {
        SysUser u = loadEnabled(login.id());
        return UserVO.from(u, PermissionResolver.permissions(u.getRole()));
    }

    /** 修改本人密码; 成功后旧 token 全部失效, 返回新令牌以便前端无感续用。 */
    @Transactional
    public TokenVO changePassword(LoginUser login, ChangePasswordReq req) {
        SysUser u = loadEnabled(login.id());
        if (u.getPasswordHash() == null || u.getPasswordHash().isBlank()) {
            throw new BizException(ErrorCode.FORBIDDEN, "该账号不支持修改密码(游客或统一身份认证账号)");
        }
        if (!passwordEncoder.matches(req.oldPassword(), u.getPasswordHash())) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS, "原密码错误");
        }
        PasswordPolicy.check(req.newPassword());
        if (req.oldPassword().equals(req.newPassword())) {
            throw BizException.badRequest("新密码不能与原密码相同");
        }
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .set(SysUser::getPasswordHash, passwordEncoder.encode(req.newPassword()))
                .eq(SysUser::getId, u.getId()));
        int tv = tokenVersionService.bump(u.getId());
        u.setTokenVersion(tv);
        return issue(u, false);
    }

    public UserVO updatePreferences(LoginUser login, boolean noviceMode) {
        SysUser u = loadEnabled(login.id());
        // 游客为共享账号, 偏好不落库(前端本地保存)
        if (login.role() != Role.GUEST) {
            userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .set(SysUser::getNoviceMode, noviceMode).eq(SysUser::getId, u.getId()));
        }
        u.setNoviceMode(noviceMode);
        return UserVO.from(u, PermissionResolver.permissions(u.getRole()));
    }

    // ------------------------------------------------------------------ 内部

    private SysUser loadEnabled(Long id) {
        SysUser u = userMapper.selectById(id);
        if (u == null) throw new BizException(ErrorCode.UNAUTHORIZED);
        if (!Boolean.TRUE.equals(u.getEnabled())) throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        return u;
    }

    /**
     * 签发 access/refresh token。bindContext=true 时把用户写入当前请求的 SecurityContext,
     * 使登录接口的审计日志能记录到登录人(请求结束后无状态上下文自动清理)。
     */
    private TokenVO issue(SysUser u, boolean bindContext) {
        Role role = Role.valueOf(u.getRole());
        LoginUser lu = new LoginUser(u.getId(), u.getUsername(), u.getName(), role);
        int tv = u.getTokenVersion() == null ? 0 : u.getTokenVersion();
        if (bindContext) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    lu, null, List.of(new SimpleGrantedAuthority(role.authority()))));
        }
        return new TokenVO(tokenProvider.createAccessToken(lu, tv), tokenProvider.createRefreshToken(lu, tv),
                tokenProvider.accessTtlSeconds(), UserVO.from(u, PermissionResolver.permissions(role)));
    }
}
