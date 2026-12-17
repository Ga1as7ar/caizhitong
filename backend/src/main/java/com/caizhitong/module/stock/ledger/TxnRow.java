package com.caizhitong.module.stock.ledger;

import lombok.Data;

import java.math.BigDecimal;

/** 合并语句(扣减批次 + 更新材料总库存 + 写流水)RETURNING 的结果行。 */
@Data
public class TxnRow {
    private Long id;
    private Long batchId;
    private Long itemId;
    private Long categoryId;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
}
