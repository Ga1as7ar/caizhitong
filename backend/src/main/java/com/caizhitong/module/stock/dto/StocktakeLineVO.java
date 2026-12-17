package com.caizhitong.module.stock.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 盘点明细视图。diffQty = actualQty - bookQty(未盘为空)。 */
@Data
public class StocktakeLineVO {
    private Long id;
    private Long batchId;
    private String batchCode;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String unit;
    private String location;
    private java.math.BigDecimal bookQty;
    private BigDecimal actualQty;
    private BigDecimal diffQty;
    private Long checkedBy;
    private String checkedByName;
    private OffsetDateTime checkedAt;
    private String remark;
}
