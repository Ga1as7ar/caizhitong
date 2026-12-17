package com.caizhitong.module.stock.ledger;

import lombok.Data;

import java.math.BigDecimal;

/** 批次条件更新 RETURNING 的结果行: 操作后结存 + 记账所需冗余字段。 */
@Data
public class BatchMoveRow {
    private Long batchId;
    private Long itemId;
    private Long categoryId;
    /** 操作后批次结存 */
    private BigDecimal balanceAfter;
    private BigDecimal unitPrice;
}
