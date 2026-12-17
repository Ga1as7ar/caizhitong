package com.caizhitong.module.notify;

/**
 * 通知渠道扩展点。新增渠道(如短信、钉钉)只需实现本接口并注册为 Spring Bean。
 */
public interface NotificationChannel {
    /** 渠道编码: INAPP / EMAIL / WECOM, 记录到 stock_alert.notify_channels。 */
    String code();

    /** 当前是否启用(通常读取 sys_config 开关)。 */
    boolean enabled();

    /** 该渠道是否处理此类消息(例如企业微信机器人只推送预警)。 */
    default boolean supports(NotificationMessage msg) {
        return true;
    }

    /**
     * 发送。实现应自行捕获异常并返回 false, 不得影响其他渠道。
     *
     * @return 是否发送成功
     */
    boolean send(NotificationMessage msg);
}
