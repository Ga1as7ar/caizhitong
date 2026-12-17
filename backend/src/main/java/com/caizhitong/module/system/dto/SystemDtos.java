package com.caizhitong.module.system.dto;

import com.caizhitong.common.api.PageQuery;
import com.caizhitong.common.audit.AuditRecord;
import com.caizhitong.domain.entity.SysConfig;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;

/** 审计日志/系统配置 DTO(docs/API.md §6)。 */
public final class SystemDtos {
    private SystemDtos() {
    }

    /**
     * 审计日志查询。from/to 支持日期(2026-11-10, to 含当天)或带时区时间(2026-11-10T09:30:00+08:00)。
     */
    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class AuditLogQuery extends PageQuery {
        private Long userId;
        private String module;
        private String action;
        private Boolean success;
        private String from;
        private String to;
        /** 匹配 用户名/目标/IP/错误信息 */
        private String keyword;
    }

    public record AuditLogVO(Long id, Long userId, String username, String module, String action, String target,
                             JsonNode detail, String ip, String userAgent, Boolean success, String errorMsg,
                             Integer costMs, OffsetDateTime createdAt) {
        public static AuditLogVO from(AuditRecord r) {
            return new AuditLogVO(r.getId(), r.getUserId(), r.getUsername(), r.getModule(), r.getAction(),
                    r.getTarget(), r.getDetail(), r.getIp(), r.getUserAgent(), r.getSuccess(), r.getErrorMsg(),
                    r.getCostMs(), r.getCreatedAt());
        }
    }

    public record SysConfigVO(String configKey, String configValue, String valueType, String description) {
        public static SysConfigVO from(SysConfig c) {
            return new SysConfigVO(c.getConfigKey(), c.getConfigValue(), c.getValueType(), c.getDescription());
        }
    }

    /** value 允许为空串(如关闭 Webhook), 但不能为 null。 */
    public record ConfigUpdateReq(@NotNull(message = "value 不能为空") @Size(max = 1024) String value) {
    }
}
