package com.caizhitong.security;

import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.domain.mapper.SysUserMapper;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 基于 Caffeine 的 token_version 校验(60s 过期, 用户改密/禁用/改角色时调用 {@link #evict(Long)} 立即生效)。
 * 用户被禁用或删除时返回 -1, 使其所有 token 失效。
 */
@Component
@RequiredArgsConstructor
public class CachedTokenVersionChecker implements TokenVersionChecker {

    private final SysUserMapper userMapper;

    private final LoadingCache<Long, Integer> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(60))
            .maximumSize(10_000)
            .build(this::load);

    private Integer load(Long userId) {
        SysUser u = userMapper.selectById(userId);
        if (u == null || !Boolean.TRUE.equals(u.getEnabled())) {
            return -1;
        }
        return u.getTokenVersion() == null ? 0 : u.getTokenVersion();
    }

    @Override
    public boolean isValid(Long userId, int tokenVersion) {
        Integer current = cache.get(userId);
        return current != null && current >= 0 && current == tokenVersion;
    }

    /** 用户信息(密码/启用状态/角色)变更后调用。 */
    public void evict(Long userId) {
        cache.invalidate(userId);
    }
}
