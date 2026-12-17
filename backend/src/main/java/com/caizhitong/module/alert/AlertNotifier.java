package com.caizhitong.module.alert;

import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.notify.EmailChannel;
import com.caizhitong.module.notify.NotificationMessage;
import com.caizhitong.module.notify.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 预警通知: "认领"所有未通知(notified_at IS NULL)的未关闭预警 → 合并为一条消息发送 → 记录 notify_channels。
 * 认领用 {@code UPDATE ... WHERE notified_at IS NULL RETURNING}, 并发调用时每条预警只会被一个线程认领, 保证只通知一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertNotifier {
    static final List<String> RECEIVER_ROLES = List.of("LAB_ADMIN", "PURCHASER", "ADMIN");
    /** 单条合并消息中最多列出的预警数。 */
    static final int MAX_LIST = 20;

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final SysConfigService sysConfig;

    @Async
    public void notifyPendingAsync() {
        notifyPending();
    }

    /** @return 本次通知的预警数量 */
    public int notifyPending() {
        List<Map<String, Object>> claimed = jdbc.queryForList("""
                WITH c AS (
                  UPDATE stock_alert SET notified_at = now()
                  WHERE notified_at IS NULL AND status <> 'RESOLVED'
                  RETURNING id, alert_type, message
                )
                SELECT * FROM c ORDER BY id
                """);
        if (claimed.isEmpty()) return 0;
        long low = claimed.stream().filter(m -> "LOW_STOCK".equals(m.get("alert_type"))).count();
        long expiring = claimed.stream().filter(m -> "EXPIRING".equals(m.get("alert_type"))).count();
        long expired = claimed.stream().filter(m -> "EXPIRED".equals(m.get("alert_type"))).count();
        String title = "库存预警: " + summary(low, expiring, expired);
        StringBuilder text = new StringBuilder();
        StringBuilder md = new StringBuilder("### <font color=\"warning\">材智通库存预警</font>\n> " + summary(low, expiring, expired) + "\n");
        int i = 0;
        for (Map<String, Object> m : claimed) {
            if (i++ >= MAX_LIST) {
                text.append("… 另有 ").append(claimed.size() - MAX_LIST).append(" 条, 请登录系统查看\n");
                md.append("> … 另有 ").append(claimed.size() - MAX_LIST).append(" 条\n");
                break;
            }
            String type = typeName((String) m.get("alert_type"));
            text.append(i).append(". [").append(type).append("] ").append(m.get("message")).append('\n');
            md.append("> [").append(type).append("] ").append(m.get("message")).append('\n');
        }
        NotificationMessage msg = new NotificationMessage("ALERT", title, text.toString().trim(), md.toString(), "/alerts",
                notifications.userIdsByRoles(RECEIVER_ROLES),
                EmailChannel.parseEmails(sysConfig.getString(SysConfigService.Keys.ALERT_EMAIL_RECIPIENTS, "")));
        List<String> channels = notifications.dispatch(msg);
        String codes = channels.isEmpty() ? "NONE" : String.join(",", channels);
        jdbc.update("UPDATE stock_alert SET notify_channels = ? WHERE id = ANY(?::bigint[])", codes,
                claimed.stream().map(m -> String.valueOf(m.get("id"))).collect(java.util.stream.Collectors.joining(",", "{", "}")));
        return claimed.size();
    }

    static String summary(long low, long expiring, long expired) {
        StringBuilder sb = new StringBuilder();
        if (low > 0) sb.append("低库存 ").append(low).append(" 项 ");
        if (expiring > 0) sb.append("临期 ").append(expiring).append(" 批 ");
        if (expired > 0) sb.append("过期 ").append(expired).append(" 批");
        return sb.toString().trim();
    }

    static String typeName(String t) {
        return switch (t) {
            case "LOW_STOCK" -> "低库存";
            case "EXPIRING" -> "临期";
            case "EXPIRED" -> "过期";
            default -> t;
        };
    }
}
