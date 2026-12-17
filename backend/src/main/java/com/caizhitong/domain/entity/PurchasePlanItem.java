package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import lombok.Data;

/** 采购计划明细 (purchase_plan_item) */
@Data
@TableName("purchase_plan_item")
public class PurchasePlanItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private Long itemId;
    private Long alertId;
    private BigDecimal qty;
    private BigDecimal estPrice;
    private BigDecimal amount;
    private String remark;
}
