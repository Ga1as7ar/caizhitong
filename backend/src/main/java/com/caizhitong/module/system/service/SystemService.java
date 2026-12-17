package com.caizhitong.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.audit.AuditRecord;
import com.caizhitong.common.audit.AuditRecordMapper;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.SysConfig;
import com.caizhitong.domain.mapper.SysConfigMapper;
import com.caizhitong.module.system.dto.SystemDtos.AuditLogQuery;
import com.caizhitong.module.system.dto.SystemDtos.AuditLogVO;
import com.caizhitong.module.system.dto.SystemDtos.SysConfigVO;
import com.caizhitong.module.system.support.SqlLike;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 审计日志查询与系统参数读写(仅 ADMIN)。 */
@Service
@RequiredArgsConstructor
public class SystemService {
    private final AuditRecordMapper auditMapper;
    private final SysConfigMapper configMapper;
    private final SysConfigService sysConfigService;
    private final ObjectMapper objectMapper;

    // ------------------------------------------------------------------ 审计日志

    public PageResult<AuditLogVO> auditLogs(AuditLogQuery q) {
        OffsetDateTime from = parseTime(q.getFrom(), false);
        OffsetDateTime to = parseTime(q.getTo(), true);
        LambdaQueryWrapper<AuditRecord> w = Wrappers.<AuditRecord>lambdaQuery()
                .eq(q.getUserId() != null, AuditRecord::getUserId, q.getUserId())
                .eq(notBlank(q.getModule()), AuditRecord::getModule, trimUpper(q.getModule()))
                .eq(notBlank(q.getAction()), AuditRecord::getAction, trimUpper(q.getAction()))
                .eq(q.getSuccess() != null, AuditRecord::getSuccess, q.getSuccess())
                .ge(from != null, AuditRecord::getCreatedAt, from)
                .lt(to != null, AuditRecord::getCreatedAt, to);
        String like = SqlLike.contains(q.getKeyword());
        if (like != null) {
            w.and(x -> x.apply("username ILIKE {0}", like).or().apply("target ILIKE {0}", like)
                    .or().apply("ip ILIKE {0}", like).or().apply("error_msg ILIKE {0}", like));
        }
        w.orderByDesc(AuditRecord::getCreatedAt).orderByDesc(AuditRecord::getId);
        return PageResult.of(auditMapper.selectPage(q.toPage(), w), AuditLogVO::from);
    }

    /**
     * 解析时间参数: 日期 yyyy-MM-dd(作为上限时取次日零点, 即包含当天)或 ISO-8601 带时区时间。
     */
    static OffsetDateTime parseTime(String s, boolean upper) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        try {
            if (t.length() == 10) {
                LocalDate d = LocalDate.parse(t);
                return (upper ? d.plusDays(1) : d).atStartOfDay(DocNoGenerator.ZONE).toOffsetDateTime();
            }
            return OffsetDateTime.parse(t);
        } catch (DateTimeParseException e) {
            throw BizException.badRequest("时间格式错误: " + t + "(应为 2026-11-10 或 2026-11-10T09:30:00+08:00)");
        }
    }

    // ------------------------------------------------------------------ 系统配置

    public List<SysConfigVO> configs() {
        return sysConfigService.listAll().stream()
                .sorted(Comparator.comparing(SysConfig::getConfigKey))
                .map(SysConfigVO::from).toList();
    }

    /** 修改配置: key 必须已存在, 值按 value_type 校验。 */
    public SysConfigVO updateConfig(String key, String value) {
        SysConfig c = configMapper.selectById(key);
        if (c == null) throw BizException.notFound("配置项 " + key);
        String v = value.trim();
        validate(c.getValueType(), key, v);
        sysConfigService.set(key, v);
        return SysConfigVO.from(configMapper.selectById(key));
    }

    private void validate(String type, String key, String v) {
        String t = type == null ? "STRING" : type.toUpperCase(Locale.ROOT);
        switch (t) {
            case "NUMBER" -> {
                try {
                    if (new BigDecimal(v).signum() < 0) throw BizException.badRequest(key + " 不能为负数");
                } catch (NumberFormatException e) {
                    throw BizException.badRequest(key + " 必须是数字");
                }
            }
            case "BOOLEAN" -> {
                if (!"true".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
                    throw BizException.badRequest(key + " 只能是 true 或 false");
                }
            }
            case "JSON" -> {
                try {
                    objectMapper.readTree(v);
                } catch (Exception e) {
                    throw BizException.badRequest(key + " 必须是合法 JSON");
                }
            }
            default -> {
                // STRING 不做额外校验
            }
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String trimUpper(String s) {
        return s == null ? null : s.trim().toUpperCase(Locale.ROOT);
    }
}
