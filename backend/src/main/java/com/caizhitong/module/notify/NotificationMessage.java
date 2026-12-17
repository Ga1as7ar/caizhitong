package com.caizhitong.module.notify;

import java.util.Collection;
import java.util.List;

/**
 * 一条待发送的通知(与渠道无关)。
 *
 * @param type          ALERT / APPROVAL / INBOUND / SYSTEM
 * @param title         标题(站内信标题 / 邮件主题)
 * @param content       纯文本正文(站内信 / 邮件)
 * @param markdown      企业微信 markdown 正文(为空时使用 content)
 * @param link          前端路由, 如 /alerts
 * @param userIds       站内信/邮件的接收用户
 * @param extraEmails   额外邮件接收人(如 sys_config alert.email.recipients)
 */
public record NotificationMessage(String type, String title, String content, String markdown, String link,
                                  Collection<Long> userIds, Collection<String> extraEmails) {
    public NotificationMessage {
        userIds = userIds == null ? List.of() : List.copyOf(userIds);
        extraEmails = extraEmails == null ? List.of() : List.copyOf(extraEmails);
    }
}
