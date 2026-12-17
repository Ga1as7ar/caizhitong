package com.caizhitong.module.notify;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** 通知分发: 依次调用所有启用且支持该消息的渠道, 返回发送成功的渠道编码。 */
@Slf4j
@Service
public class NotificationService {
    private final List<NotificationChannel> channels;
    private final JdbcTemplate jdbc;

    public NotificationService(List<NotificationChannel> channels, JdbcTemplate jdbc) {
        this.channels = channels;
        this.jdbc = jdbc;
    }

    public List<String> dispatch(NotificationMessage msg) {
        List<String> ok = new ArrayList<>();
        for (NotificationChannel ch : channels) {
            try {
                if (ch.enabled() && ch.supports(msg) && ch.send(msg)) ok.add(ch.code());
            } catch (Exception e) {
                log.warn("通知渠道 {} 异常: {}", ch.code(), e.getMessage());
            }
        }
        log.info("通知已发送 [{}] {} -> {}", msg.type(), msg.title(), ok);
        return ok;
    }

    /** 指定角色的启用用户 ID(用于站内信接收人)。 */
    public List<Long> userIdsByRoles(Collection<String> roles) {
        return jdbc.queryForList("SELECT id FROM sys_user WHERE deleted = 0 AND enabled AND role = ANY(?::varchar[]) ORDER BY id",
                Long.class, "{" + String.join(",", roles) + "}");
    }
}
