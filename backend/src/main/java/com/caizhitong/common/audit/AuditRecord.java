package com.caizhitong.common.audit;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.caizhitong.common.config.JsonbTypeHandler;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

import java.time.OffsetDateTime;

/** audit_log 表实体。 */
@Data
@TableName(value = "audit_log", autoResultMap = true)
public class AuditRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    private String module;
    private String action;
    private String target;
    @TableField(typeHandler = JsonbTypeHandler.class)
    private JsonNode detail;
    private String ip;
    private String userAgent;
    private Boolean success;
    private String errorMsg;
    private Integer costMs;
    private OffsetDateTime createdAt;
}
