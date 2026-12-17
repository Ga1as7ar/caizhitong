package com.caizhitong.module.stock.dto;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 单据视图(docs/API.md §14 DocVO)。 */
@Data
public class DocVO {
    private Long id;
    private String docNo;
    private String docType;
    private String status;
    private Long applicantId;
    private String applicantName;
    private Long approverId;
    private String approverName;
    private OffsetDateTime approvedAt;
    private String approveComment;
    private String projectNo;
    private String courseCode;
    private String semesterCode;
    private String usage;
    private String source;
    private BigDecimal totalQty;
    private BigDecimal totalAmount;
    private Long supplierId;
    private String supplierName;
    private Long refDocId;
    /** fileId 数组(JSONB 原样输出为 number[]) */
    private JsonNode attachments;
    private String remark;
    private OffsetDateTime createdAt;
}
