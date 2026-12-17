package com.caizhitong.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * JWT 签发与校验 (HS256)。access token 携带 uid/role/name/tv(token_version),
 * 校验时不查库; token_version 用于改密/禁用后的强制下线 (由 TokenVersionCache 判定)。
 */
@Component
public class JwtTokenProvider {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final JwtProperties props;
    private final SecretKey key;

    public JwtTokenProvider(JwtProperties props) {
        this.props = props;
        byte[] bytes = props.secret() == null ? new byte[0] : props.secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("czt.jwt.secret 长度必须 >= 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    public String createAccessToken(LoginUser user, int tokenVersion) {
        return build(user, tokenVersion, TYPE_ACCESS, props.accessTtl().toSeconds());
    }

    public String createRefreshToken(LoginUser user, int tokenVersion) {
        return build(user, tokenVersion, TYPE_REFRESH, props.refreshTtl().toSeconds());
    }

    public long accessTtlSeconds() {
        return props.accessTtl().toSeconds();
    }

    private String build(LoginUser user, int tv, String type, long ttlSeconds) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(props.issuer())
                .subject(String.valueOf(user.id()))
                .claim("un", user.username())
                .claim("nm", user.name())
                .claim("role", user.role().name())
                .claim("tv", tv)
                .claim("typ", type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key)
                .compact();
    }

    /** 解析并校验签名/过期/类型, 失败返回 empty。 */
    public Optional<ParsedToken> parse(String token, String expectedType) {
        try {
            Claims c = Jwts.parser().verifyWith(key).requireIssuer(props.issuer()).build()
                    .parseSignedClaims(token).getPayload();
            if (!expectedType.equals(c.get("typ", String.class))) {
                return Optional.empty();
            }
            LoginUser u = new LoginUser(Long.valueOf(c.getSubject()), c.get("un", String.class),
                    c.get("nm", String.class), Role.valueOf(c.get("role", String.class)));
            Integer tv = c.get("tv", Integer.class);
            return Optional.of(new ParsedToken(u, tv == null ? 0 : tv, c.getId(), c.getExpiration().toInstant()));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public record ParsedToken(LoginUser user, int tokenVersion, String jti, Instant expiresAt) {
    }
}
