package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.caizhitong.common.config.JsonbTypeHandler;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 出入库单据头 (stock_document) */
@Data
@TableName(value = "stock_document", autoResultMap = true)
public class StockDocument {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String docNo;
    /** IN/OUT/RETURN/SCRAP/ADJUST */
    private String docType;
    /** PENDING_APPROVAL/COMPLETED/REJECTED/CANCELLED */
    private String status;
    private Long applicantId;
    private Long approverId;
    private OffsetDateTime approvedAt;
    private String approveComment;
    private String projectNo;
    private String courseCode;
    private String semesterCode;
    private String usage;
    /** MANUAL/SCAN/IMPORT */
    private String source;
    private BigDecimal totalQty;
    private BigDecimal totalAmount;
    private Long supplierId;
    private Long refDocId;
    /** [fileId,...] */
    @TableField(typeHandler = JsonbTypeHandler.class)
    private JsonNode attachments;
    /** 待审批申请明细 */
    @TableField(typeHandler = JsonbTypeHandler.class)
    private JsonNode payload;
    private String remark;
    private String idempotencyKey;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
