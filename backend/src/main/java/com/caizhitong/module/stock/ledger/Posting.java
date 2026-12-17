package com.caizhitong.module.stock.ledger;

import lombok.Data;
import lombok.experimental.Accessors;

import java.math.BigDecimal;

/**
 * 一笔对已有批次的记账指令(扣减或回加)。数量由 {@link #qty} 给出且恒为正, 方向由 {@link #increase} 决定。
 * 未指定的追溯字段(项目/学期/用途/操作人)默认取单据头。
 */
@Data
@Accessors(chain = true)
public class Posting {
    private Long batchId;
    /** 正数 */
    private BigDecimal qty;
    /** true=回加(归还/盘盈), false=扣减(领用/报废/盘亏) */
    private boolean increase;
    /** 是否由 FEFO 自动分配: 扣减失败时抛 StaleAllocationException 供上层重试, 而不是直接 4001 */
    private boolean autoAllocated;
    /** 覆盖单价(归还沿用原领用事务单价), 为空取批次单价 */
    private BigDecimal unitPrice;
    private Long refTxnId;
    /** 事务归属人, 为空取单据 applicantId (归还时为原领用人, 保证"OUT-RETURN"按人口径正确) */
    private Long userId;
    private String projectNo;
    private String courseCode;
    private String semesterCode;
    private String usage;
    private String remark;
    /** 是否把 qty 以负数写入 stock_transaction (仅 ADJUST 盘亏使用) */
    private boolean signedNegative;
}
