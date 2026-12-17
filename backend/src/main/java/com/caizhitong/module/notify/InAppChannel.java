package com.caizhitong.module.notify;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/** 站内信: 批量写入 sys_notification。始终启用。 */
@Slf4j
@Order(1)
@Component
@RequiredArgsConstructor
public class InAppChannel implements NotificationChannel {
    private final JdbcTemplate jdbc;

    @Override
    public String code() {
        return "INAPP";
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean send(NotificationMessage msg) {
        if (msg.userIds().isEmpty()) return false;
        try {
            List<Long> ids = List.copyOf(msg.userIds());
            jdbc.batchUpdate("INSERT INTO sys_notification (user_id, type, title, content, link) VALUES (?, ?, ?, ?, ?)",
                    ids, 500, (ps, uid) -> {
                        ps.setLong(1, uid);
                        ps.setString(2, msg.type());
                        ps.setString(3, cut(msg.title(), 128));
                        ps.setString(4, cut(msg.content(), 1024));
                        ps.setString(5, cut(msg.link(), 256));
                    });
            return true;
        } catch (Exception e) {
            log.warn("站内信写入失败: {}", msg.title(), e);
            return false;
        }
    }

    static String cut(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
