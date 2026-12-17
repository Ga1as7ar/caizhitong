package com.caizhitong.module.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * 登录失败限流: 按 "用户名(小写)+客户端 IP" 计数, 10 分钟窗口内连续失败 5 次即锁定 10 分钟。
 * 计数条目以最后一次失败时间为起点 10 分钟后过期(Caffeine expireAfterWrite), 登录成功后清零。
 * 锁定期间不再验证密码(也不再累加), 防止暴力破解与借登录接口探测密码。
 * 单实例内存实现; 多实例部署可替换为 Redis 实现。
 */
@Component
public class LoginAttemptLimiter {
    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(10);

    private final Cache<String, Integer> failures = Caffeine.newBuilder()
            .expireAfterWrite(LOCK_DURATION)
            .maximumSize(100_000)
            .build();

    private static String key(String username, String ip) {
        return (username == null ? "" : username.trim().toLowerCase(Locale.ROOT)) + "|" + (ip == null ? "" : ip);
    }

    public boolean isLocked(String username, String ip) {
        Integer n = failures.getIfPresent(key(username, ip));
        return n != null && n >= MAX_FAILURES;
    }

    /** 记录一次失败, 返回累计失败次数。 */
    public int recordFailure(String username, String ip) {
        Integer n = failures.asMap().merge(key(username, ip), 1, Integer::sum);
        return n == null ? 1 : n;
    }

    public void reset(String username, String ip) {
        failures.invalidate(key(username, ip));
    }

    /** 剩余可尝试次数。 */
    public int remaining(int failuresSoFar) {
        return Math.max(0, MAX_FAILURES - failuresSoFar);
    }
}
