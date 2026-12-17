package com.caizhitong.common.event;

import java.util.Collection;

/**
 * 库存变动事件。库存模块在任何改变 material_item.total_stock / stock_batch.quantity 的事务中发布,
 * 预警模块以 @TransactionalEventListener(phase = AFTER_COMMIT) + @Async 监听, 重新评估这些材料的安全库存。
 *
 * @param itemIds  受影响材料 ID
 * @param txnType  IN / OUT / RETURN / SCRAP / ADJUST
 * @param docId    单据 ID
 */
public record StockChangedEvent(Collection<Long> itemIds, String txnType, Long docId) {
}
