package com.caizhitong.module.notify;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** §20 我的站内通知(只能操作本人的通知)。 */
@Tag(name = "站内通知")
@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class NotificationController {
    private final JdbcTemplate jdbc;

    public record NotificationVO(Long id, String type, String title, String content, String link, boolean isRead,
                                 OffsetDateTime createdAt) {
    }

    @Operation(summary = "我的站内通知")
    @GetMapping
    public R<PageResult<NotificationVO>> page(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                              @RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        Long uid = SecurityUtils.currentUserId();
        long p = Math.max(1, page), s = Math.min(500, Math.max(1, size));
        String where = " WHERE user_id = ?" + (unreadOnly ? " AND NOT is_read" : "");
        Long total = jdbc.queryForObject("SELECT count(*) FROM sys_notification" + where, Long.class, uid);
        List<NotificationVO> rows = jdbc.query("SELECT * FROM sys_notification" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, n) -> new NotificationVO(rs.getLong("id"), rs.getString("type"), rs.getString("title"),
                        rs.getString("content"), rs.getString("link"), rs.getBoolean("is_read"),
                        rs.getTimestamp("created_at").toInstant().atZone(java.time.ZoneId.of("Asia/Shanghai")).toOffsetDateTime()),
                uid, s, (p - 1) * s);
        return R.ok(PageResult.of(rows, total == null ? 0 : total, p, s));
    }

    @Operation(summary = "未读数")
    @GetMapping("/unread-count")
    public R<Map<String, Long>> unreadCount() {
        Long c = jdbc.queryForObject("SELECT count(*) FROM sys_notification WHERE user_id = ? AND NOT is_read",
                Long.class, SecurityUtils.currentUserId());
        return R.ok(Map.of("count", c == null ? 0 : c));
    }

    @Operation(summary = "标记已读")
    @PostMapping("/{id}/read")
    public R<Void> read(@PathVariable Long id) {
        int n = jdbc.update("UPDATE sys_notification SET is_read = TRUE WHERE id = ? AND user_id = ?", id, SecurityUtils.currentUserId());
        if (n == 0) throw BizException.notFound("通知");
        return R.ok();
    }

    @Operation(summary = "全部标记已读")
    @PostMapping("/read-all")
    public R<Map<String, Integer>> readAll() {
        int n = jdbc.update("UPDATE sys_notification SET is_read = TRUE WHERE user_id = ? AND NOT is_read", SecurityUtils.currentUserId());
        return R.ok(Map.of("count", n));
    }
}
