package com.caizhitong.common.util;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class WebUtils {
    private WebUtils() {
    }

    /** 取客户端 IP(经 Nginx 反代时读取 X-Forwarded-For 首个地址)。 */
    public static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int idx = xff.indexOf(',');
            return (idx > 0 ? xff.substring(0, idx) : xff).trim();
        }
        String real = req.getHeader("X-Real-IP");
        return real != null && !real.isBlank() ? real : req.getRemoteAddr();
    }

    /** 设置下载响应头(支持中文文件名, RFC 5987)。 */
    public static void setDownloadHeader(HttpServletResponse res, String fileName, String contentType) {
        res.setContentType(contentType);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        res.setHeader("Content-Disposition", "attachment; filename=\"" + encoded + "\"; filename*=UTF-8''" + encoded);
        res.setHeader("Cache-Control", "no-store");
    }
}
