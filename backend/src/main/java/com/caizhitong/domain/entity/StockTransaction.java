package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 库存事务明细 (stock_transaction) */
@Data
@TableName("stock_transaction")
public class StockTransaction {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long docId;
    private Long batchId;
    private Long itemId;
    private Long categoryId;
    /** IN/OUT/RETURN/SCRAP/ADJUST */
    private String txnType;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private Long userId;
    private String projectNo;
    private String courseCode;
    private String semesterCode;
    private String usage;
    private Long refTxnId;
    private BigDecimal returnedQty;
    private String remark;
    private OffsetDateTime createTime;
}
