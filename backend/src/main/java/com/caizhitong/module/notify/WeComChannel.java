package com.caizhitong.module.notify;

import com.caizhitong.common.sysconfig.SysConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * 企业微信群机器人(Webhook, markdown 消息)。开关: alert.wecom.enabled + alert.wecom.webhook。
 * 仅推送预警类消息(type=ALERT), 避免把个人审批信息发到群里。
 */
@Slf4j
@Order(3)
@Component
public class WeComChannel implements NotificationChannel {
    /** 企业微信 markdown 内容上限 4096 字节, 留余量。 */
    static final int MAX_CONTENT = 3800;

    private final SysConfigService sysConfig;
    private final RestClient client;

    public WeComChannel(SysConfigService sysConfig, RestClient.Builder builder) {
        this.sysConfig = sysConfig;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(3000);
        rf.setReadTimeout(5000);
        this.client = builder.clone().requestFactory(rf).build();
    }

    @Override
    public String code() {
        return "WECOM";
    }

    @Override
    public boolean enabled() {
        return sysConfig.getBoolean(SysConfigService.Keys.ALERT_WECOM_ENABLED, false)
                && !sysConfig.getString(SysConfigService.Keys.ALERT_WECOM_WEBHOOK, "").isBlank();
    }

    @Override
    public boolean supports(NotificationMessage msg) {
        return "ALERT".equals(msg.type());
    }

    @Override
    public boolean send(NotificationMessage msg) {
        String url = sysConfig.getString(SysConfigService.Keys.ALERT_WECOM_WEBHOOK, "");
        if (url.isBlank()) return false;
        String content = msg.markdown() != null ? msg.markdown() : "**" + msg.title() + "**\n" + msg.content();
        if (content.length() > MAX_CONTENT) content = content.substring(0, MAX_CONTENT) + "\n…";
        try {
            Map<?, ?> resp = client.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("msgtype", "markdown", "markdown", Map.of("content", content)))
                    .retrieve().body(Map.class);
            Object code = resp == null ? null : resp.get("errcode");
            if (code != null && !"0".equals(String.valueOf(code))) {
                log.warn("企业微信机器人返回错误: {}", resp);
                return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("企业微信机器人推送失败: {}", e.getMessage());
            return false;
        }
    }
}
