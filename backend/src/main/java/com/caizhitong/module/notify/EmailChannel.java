package com.caizhitong.module.notify;

import com.caizhitong.common.sysconfig.SysConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 邮件渠道(JavaMailSender)。开关: sys_config alert.email.enabled。
 * 接收人 = 目标用户的邮箱 + 消息附带的额外邮箱; 发送失败只记日志, 并重试 1 次。
 */
@Slf4j
@Order(2)
@Component
public class EmailChannel implements NotificationChannel {
    static final long RETRY_DELAY_MS = 1000;

    private final ObjectProvider<JavaMailSender> mailSender;
    private final SysConfigService sysConfig;
    private final JdbcTemplate jdbc;
    private final String from;

    public EmailChannel(ObjectProvider<JavaMailSender> mailSender, SysConfigService sysConfig, JdbcTemplate jdbc,
                        @Value("${czt.mail.from:caizhitong@localhost}") String from) {
        this.mailSender = mailSender;
        this.sysConfig = sysConfig;
        this.jdbc = jdbc;
        this.from = from;
    }

    @Override
    public String code() {
        return "EMAIL";
    }

    @Override
    public boolean enabled() {
        return mailSender.getIfAvailable() != null && sysConfig.getBoolean(SysConfigService.Keys.ALERT_EMAIL_ENABLED, false);
    }

    @Override
    public boolean send(NotificationMessage msg) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) return false;
        Set<String> to = new LinkedHashSet<>();
        if (!msg.userIds().isEmpty()) {
            to.addAll(jdbc.queryForList("SELECT email FROM sys_user WHERE id = ANY(?::bigint[]) AND email IS NOT NULL AND email <> ''"
                    + " AND deleted = 0 AND enabled", String.class, toArray(msg)));
        }
        msg.extraEmails().stream().map(String::trim).filter(s -> s.contains("@")).forEach(to::add);
        if (to.isEmpty()) return false;
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(from);
        m.setTo(to.toArray(String[]::new));
        m.setSubject("[材智通] " + msg.title());
        String base = sysConfig.getString(SysConfigService.Keys.PUBLIC_BASE_URL, "");
        m.setText(msg.content() + (msg.link() != null && !base.isBlank() ? "\n\n查看详情: " + base + msg.link() : "")
                + "\n\n—— 材智通智慧材料库(系统邮件, 请勿回复)");
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                sender.send(m);
                return true;
            } catch (Exception e) {
                if (attempt == 1) {
                    log.warn("邮件发送失败, {}ms 后重试一次: {} -> {}: {}", RETRY_DELAY_MS, msg.title(), to, e.getMessage());
                    try {
                        Thread.sleep(RETRY_DELAY_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                } else {
                    log.error("邮件重试仍失败, 放弃: {} -> {}: {}", msg.title(), to, e.getMessage());
                }
            }
        }
        return false;
    }

    /** 解析逗号/分号分隔的邮箱列表。 */
    public static Set<String> parseEmails(String s) {
        Set<String> r = new LinkedHashSet<>();
        if (s == null) return r;
        Arrays.stream(s.split("[,;，；\\s]+")).map(String::trim).filter(x -> x.contains("@")).forEach(r::add);
        return r;
    }

    private static String toArray(NotificationMessage msg) {
        return msg.userIds().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",", "{", "}"));
    }
}
