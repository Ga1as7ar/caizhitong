package com.caizhitong.security;

/**
 * 校验 JWT 中的 token_version 是否仍有效(用户未改密/未禁用)。
 * 由用户模块实现(带本地缓存), 安全过滤器每个请求调用一次, 实现必须是 O(1) 内存命中为主。
 */
public interface TokenVersionChecker {
    /** @return true 表示 token 仍有效 */
    boolean isValid(Long userId, int tokenVersion);
}
