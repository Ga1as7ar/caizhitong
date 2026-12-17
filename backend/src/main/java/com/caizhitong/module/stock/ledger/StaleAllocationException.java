package com.caizhitong.module.stock.ledger;

/**
 * FEFO 自动分配的批次在扣减时已被并发领走(条件更新影响 0 行)。
 * 由调用方回滚整个事务后重新规划分配(有限次重试), 重试耗尽再报 4001。
 */
public class StaleAllocationException extends RuntimeException {
    private final Long batchId;

    public StaleAllocationException(Long batchId) {
        super("批次 " + batchId + " 已被并发领用, 需要重新分配", null, false, false);
        this.batchId = batchId;
    }

    public Long getBatchId() {
        return batchId;
    }
}
