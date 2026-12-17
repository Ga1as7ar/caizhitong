package com.caizhitong.module.stock.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 库存事务视图(docs/API.md §14 TxnVO), 由一条 JOIN SQL 直接映射。 */
@Data
public class TxnVO {
    private Long id;
    private Long docId;
    private String docNo;
    private Long batchId;
    private String batchCode;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String unit;
    private Long categoryId;
    private String txnType;
    /** 数量: 除 ADJUST(带符号, 正=盘盈 负=盘亏)外恒为正 */
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private Long userId;
    private String userName;
    private String projectNo;
    private String courseCode;
    private String semesterCode;
    private String usage;
    private Long refTxnId;
    private BigDecimal returnedQty;
    /** 仅 OUT: qty - returnedQty */
    private BigDecimal returnableQty;
    private String remark;
    private OffsetDateTime createTime;
}
