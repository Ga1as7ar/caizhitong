package com.caizhitong.common.sysconfig;

import com.caizhitong.domain.entity.SysConfig;
import com.caizhitong.domain.mapper.SysConfigMapper;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 系统参数(sys_config)读取, 带 30s 本地缓存。所有模块通过它读取阈值类配置, 不要直接查表。
 * 已知 key 见 {@link Keys}。
 */
@Service
@RequiredArgsConstructor
public class SysConfigService {

    public static final class Keys {
        public static final String APPROVAL_THRESHOLD = "stock.approval.threshold.amount";
        public static final String MONTHLY_QUOTA_DEFAULT = "stock.monthly.quota.default";
        public static final String EXPIRE_WARN_DAYS = "stock.expire.warn.days";
        public static final String ALERT_EMAIL_ENABLED = "alert.email.enabled";
        public static final String ALERT_EMAIL_RECIPIENTS = "alert.email.recipients";
        public static final String ALERT_WECOM_ENABLED = "alert.wecom.enabled";
        public static final String ALERT_WECOM_WEBHOOK = "alert.wecom.webhook";
        public static final String PUBLIC_BASE_URL = "system.public.base-url";

        private Keys() {
        }
    }

    private final SysConfigMapper mapper;

    private final LoadingCache<String, Optional<String>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(30)).maximumSize(256)
            .build(this::load);

    private Optional<String> load(String key) {
        SysConfig c = mapper.selectById(key);
        return Optional.ofNullable(c == null ? null : c.getConfigValue());
    }

    public String getString(String key, String def) {
        return cache.get(key).filter(s -> !s.isBlank()).orElse(def);
    }

    public BigDecimal getDecimal(String key, BigDecimal def) {
        try {
            return cache.get(key).filter(s -> !s.isBlank()).map(BigDecimal::new).orElse(def);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public int getInt(String key, int def) {
        return getDecimal(key, BigDecimal.valueOf(def)).intValue();
    }

    public boolean getBoolean(String key, boolean def) {
        return cache.get(key).map(Boolean::parseBoolean).orElse(def);
    }

    public List<SysConfig> listAll() {
        return mapper.selectList(null);
    }

    public void set(String key, String value) {
        SysConfig c = mapper.selectById(key);
        if (c == null) {
            c = new SysConfig();
            c.setConfigKey(key);
            c.setConfigValue(value);
            c.setValueType("STRING");
            c.setUpdatedAt(OffsetDateTime.now());
            mapper.insert(c);
        } else {
            c.setConfigValue(value);
            c.setUpdatedAt(OffsetDateTime.now());
            mapper.updateById(c);
        }
        cache.invalidate(key);
    }
}
