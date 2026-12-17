package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 采购计划 (purchase_plan) */
@Data
@TableName("purchase_plan")
public class PurchasePlan {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String planNo;
    private String title;
    /** DRAFT/SUBMITTED/APPROVED/ORDERED/RECEIVED/CANCELLED */
    private String status;
    private Long creatorId;
    private Long approverId;
    private Long supplierId;
    private BigDecimal totalAmount;
    private Long contractFileId;
    private String remark;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
