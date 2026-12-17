package com.caizhitong.module.user.service;

import com.caizhitong.module.system.support.AfterCommit;
import com.caizhitong.security.CachedTokenVersionChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 令牌版本管理: 登出/改密/重置密码/禁用/改角色/删除时将 token_version+1, 使该用户所有已签发 JWT 立即失效。
 * 同时清除 {@link CachedTokenVersionChecker} 本地缓存(事务内立即清一次、提交后再清一次, 避免读到旧值回填)。
 */
@Service
@RequiredArgsConstructor
public class TokenVersionService {
    private final JdbcTemplate jdbc;
    private final CachedTokenVersionChecker checker;

    /** 递增并返回新的 token_version(用户不存在返回 -1)。 */
    public int bump(Long userId) {
        Integer v = jdbc.query("UPDATE sys_user SET token_version = token_version + 1, updated_at = now() "
                        + "WHERE id = ? RETURNING token_version",
                rs -> rs.next() ? rs.getInt(1) : null, userId);
        evict(userId);
        return v == null ? -1 : v;
    }

    /** 仅清除缓存(启用状态变化等不需要改版本号的场景)。 */
    public void evict(Long userId) {
        AfterCommit.run(() -> checker.evict(userId));
    }
}
