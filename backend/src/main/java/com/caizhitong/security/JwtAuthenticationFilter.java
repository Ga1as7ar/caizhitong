package com.caizhitong.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 从 Authorization: Bearer xxx (或下载场景的 ?access_token=xxx) 解析 JWT, 写入 SecurityContext。
 * 无 token / 无效 token 时不报错, 交由后续授权规则返回 401。
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;
    private final TokenVersionChecker tokenVersionChecker;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null) {
            tokenProvider.parse(token, JwtTokenProvider.TYPE_ACCESS)
                    .filter(p -> tokenVersionChecker.isValid(p.user().id(), p.tokenVersion()))
                    .ifPresent(p -> {
                        var auth = new UsernamePasswordAuthenticationToken(p.user(), null,
                                List.of(new SimpleGrantedAuthority(p.user().role().authority())));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    });
        }
        chain.doFilter(request, response);
    }

    private static String resolveToken(HttpServletRequest request) {
        String h = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (h != null && h.startsWith("Bearer ")) {
            return h.substring(7).trim();
        }
        // 文件下载/导出 (浏览器直接打开链接) 允许使用 query 参数
        String q = request.getParameter("access_token");
        return (q != null && !q.isBlank()) ? q : null;
    }
}
