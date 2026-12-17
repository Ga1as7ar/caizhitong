package com.caizhitong.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * JWT 配置。secret 至少 32 字节, 生产环境务必通过环境变量 CZT_JWT_SECRET 覆盖。
 */
@ConfigurationProperties(prefix = "czt.jwt")
public record JwtProperties(String secret, Duration accessTtl, Duration refreshTtl, String issuer) {
    public JwtProperties {
        if (accessTtl == null) accessTtl = Duration.ofHours(2);
        if (refreshTtl == null) refreshTtl = Duration.ofDays(7);
        if (issuer == null) issuer = "caizhitong";
    }
}
