package com.caizhitong.module.stock.ledger;

import com.caizhitong.common.event.StockChangedEvent;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.StockBatch;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.domain.mapper.StockBatchMapper;
import com.caizhitong.domain.mapper.StockTransactionMapper;
import com.caizhitong.module.stock.support.StockConst;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 库存记账核心 —— 系统中唯一允许修改 stock_batch.quantity / material_item.total_stock / 写 stock_transaction 的地方。
 *
 * <h3>一致性</h3>
 * 每次调用都必须处于调用方开启的事务中(Propagation.MANDATORY), 在同一事务内完成:
 * <ol>
 *   <li>批次条件更新(UPDATE ... WHERE quantity >= ? RETURNING quantity), 返回空即库存不足, 杜绝超卖;</li>
 *   <li>material_item.total_stock 增量更新(不读改写);</li>
 *   <li>写 stock_transaction(balance_after = 批次操作后结存, category_id 冗余, amount = qty*unit_price 保留 2 位);</li>
 *   <li>发布 {@link StockChangedEvent}(预警模块 AFTER_COMMIT 监听, 回滚则不会收到)。</li>
 * </ol>
 * 不变量: 对任一材料, SUM(stock_batch.quantity) == material_item.total_stock。
 *
 * <h3>防死锁</h3>
 * 加锁顺序全局一致: 先按 batchId 升序更新全部批次, 再按 itemId 升序更新材料总库存。
 * 两个并发事务都按同一全序申请行锁, 不会形成环。
 */
@Service
@RequiredArgsConstructor
public class StockLedgerService {

    private static final List<String> OUT_STATUSES = List.of(StockConst.BATCH_ACTIVE);
    /** 报废/盘亏允许处理已过期批次 */
    private static final List<String> SCRAP_STATUSES = List.of(StockConst.BATCH_ACTIVE, StockConst.BATCH_EXPIRED);

    private final StockLedgerMapper ledgerMapper;
    private final StockBatchMapper batchMapper;
    private final StockTransactionMapper txnMapper;
    private final ApplicationEventPublisher events;

    /** 入库新批次的记账指令。 */
    public record NewBatch(StockBatch batch, Long categoryId, String remark) {
    }

    /**
     * 入库: 每个 NewBatch 插入一个新批次并写 IN 事务。batch 需已填好 itemId/batchCode/barcode/quantity/unitPrice 等。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<StockTransaction> inbound(StockDocument doc, List<NewBatch> newBatches) {
        Map<Long, BigDecimal> itemDelta = new TreeMap<>();
        List<StockTransaction> txns = new ArrayList<>(newBatches.size());
        for (NewBatch nb : newBatches) {
            StockBatch b = nb.batch();
            b.setInitialQuantity(b.getQuantity());
            b.setStatus(StockConst.BATCH_ACTIVE);
            b.setInboundDocId(doc.getId());
            b.setVersion(0);
            batchMapper.insert(b);

            StockTransaction t = baseTxn(doc, StockConst.TXN_IN);
            t.setBatchId(b.getId());
            t.setItemId(b.getItemId());
            t.setCategoryId(nb.categoryId());
            t.setQty(b.getQuantity());
            t.setUnitPrice(b.getUnitPrice());
            t.setAmount(amount(b.getQuantity(), b.getUnitPrice()));
            t.setBalanceAfter(b.getQuantity());
            t.setRemark(nb.remark());
            txnMapper.insert(t);
            txns.add(t);
            itemDelta.merge(b.getItemId(), b.getQuantity(), BigDecimal::add);
        }
        applyItemDeltas(itemDelta);
        events.publishEvent(new StockChangedEvent(Set.copyOf(itemDelta.keySet()), StockConst.TXN_IN, doc.getId()));
        return txns;
    }

    /**
     * 对已有批次记账(领用 OUT / 归还 RETURN / 报废 SCRAP / 盘点调整 ADJUST)。
     * 指令按 batchId 升序执行(稳定排序, 同批次多行保持原顺序), 每行生成一条事务。
     *
     * @throws BizException             4001 库存不足 / 4003 批次不可用(非自动分配行)
     * @throws StaleAllocationException 自动分配行扣减失败(调用方应回滚并重试)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<StockTransaction> post(StockDocument doc, String txnType, List<Posting> postings) {
        if (postings.isEmpty()) {
            return List.of();
        }
        List<Posting> ordered = new ArrayList<>(postings);
        ordered.sort(Comparator.comparing(Posting::getBatchId));
        LocalDate today = LocalDate.now(DocNoGenerator.ZONE);

        // 性能: 批次是热点行(扫码领用集中在少数材料), 行锁从 UPDATE 起持有到提交。
        // 单价已知时(领用/归还), 先写非热点的月度聚合, 再进入热点行, 缩短热点行锁的持有时间。
        boolean usageFirst = preApplyMonthUsage(doc, txnType, ordered);

        if (ordered.size() == 1 && !ordered.getFirst().isIncrease()) {
            List<StockTransaction> single = postSingleDecrease(doc, txnType, ordered.getFirst(), today);
            if (!usageFirst) applyMonthUsage(txnType, single);
            events.publishEvent(new StockChangedEvent(Set.of(single.getFirst().getItemId()), txnType, doc.getId()));
            return single;
        }

        Map<Long, BigDecimal> itemDelta = new TreeMap<>();
        List<StockTransaction> txns = new ArrayList<>(ordered.size());
        for (Posting p : ordered) {
            if (p.getQty() == null || p.getQty().signum() <= 0) {
                throw BizException.badRequest("数量必须大于 0");
            }
            BatchMoveRow row = p.isIncrease()
                    ? ledgerMapper.increase(p.getBatchId(), p.getQty())
                    : decrease(txnType, p, today);
            if (row == null) {
                if (p.isIncrease()) {
                    throw new BizException(ErrorCode.BATCH_UNAVAILABLE, "批次已报废或不存在, 无法回加库存(批次ID " + p.getBatchId() + ")");
                }
                if (p.isAutoAllocated()) {
                    throw new StaleAllocationException(p.getBatchId());
                }
                throw diagnoseDecreaseFailure(txnType, p, today);
            }
            BigDecimal price = p.getUnitPrice() != null ? p.getUnitPrice() : row.getUnitPrice();
            BigDecimal signedQty = p.isSignedNegative() ? p.getQty().negate() : p.getQty();

            StockTransaction t = baseTxn(doc, txnType);
            t.setBatchId(row.getBatchId());
            t.setItemId(row.getItemId());
            t.setCategoryId(row.getCategoryId());
            t.setQty(signedQty);
            t.setUnitPrice(price);
            t.setAmount(amount(signedQty, price));
            t.setBalanceAfter(row.getBalanceAfter());
            if (p.getUserId() != null) t.setUserId(p.getUserId());
            if (p.getProjectNo() != null) t.setProjectNo(p.getProjectNo());
            if (p.getCourseCode() != null) t.setCourseCode(p.getCourseCode());
            if (p.getSemesterCode() != null) t.setSemesterCode(p.getSemesterCode());
            if (p.getUsage() != null) t.setUsage(p.getUsage());
            t.setRefTxnId(p.getRefTxnId());
            t.setRemark(p.getRemark());
            txnMapper.insert(t);
            txns.add(t);

            itemDelta.merge(row.getItemId(), p.isIncrease() ? p.getQty() : p.getQty().negate(), BigDecimal::add);
        }
        applyItemDeltas(itemDelta);
        if (!usageFirst) {
            applyMonthUsage(txnType, txns);
        }
        events.publishEvent(new StockChangedEvent(Set.copyOf(itemDelta.keySet()), txnType, doc.getId()));
        return txns;
    }

    /**
     * 若所有记账指令都带单价(领用由规划结果给出, 归还沿用原领用单价), 在扣减批次之前写入月度聚合。
     * 金额算法与逐行记账完全一致(amount(qty, unitPrice)), 因此结果与事后汇总相同。
     *
     * @return true 表示已写入, 调用方不再事后汇总
     */
    private boolean preApplyMonthUsage(StockDocument doc, String txnType, List<Posting> postings) {
        boolean out = StockConst.TXN_OUT.equals(txnType);
        if (!out && !StockConst.TXN_RETURN.equals(txnType)) return false;
        Map<Long, BigDecimal> byUser = new TreeMap<>();
        for (Posting p : postings) {
            if (p.getUnitPrice() == null || p.getQty() == null) return false;
            Long user = p.getUserId() != null ? p.getUserId() : doc.getApplicantId();
            byUser.merge(user, amount(p.getQty(), p.getUnitPrice()), BigDecimal::add);
        }
        writeMonthUsage(out, byUser);
        return true;
    }

    /**
     * 同事务增量维护 user_month_usage(OUT/RETURN 金额按归属人+当月汇总), 供月度限额 O(1) 校验。
     * 加锁顺序: 月度聚合行(按 userId 升序) → 批次(batchId 升序) → 材料(itemId 升序), 全局一致, 不引入死锁。
     */
    private void applyMonthUsage(String txnType, List<StockTransaction> txns) {
        boolean out = StockConst.TXN_OUT.equals(txnType);
        if (!out && !StockConst.TXN_RETURN.equals(txnType)) return;
        Map<Long, BigDecimal> byUser = new TreeMap<>();
        for (StockTransaction t : txns) {
            byUser.merge(t.getUserId(), t.getAmount(), BigDecimal::add);
        }
        writeMonthUsage(out, byUser);
    }

    private void writeMonthUsage(boolean out, Map<Long, BigDecimal> byUser) {
        for (Map.Entry<Long, BigDecimal> e : byUser.entrySet()) {
            if (e.getValue().signum() == 0) continue;
            if (out) {
                ledgerMapper.addMonthUsage(e.getKey(), e.getValue(), BigDecimal.ZERO);
            } else {
                ledgerMapper.addMonthUsage(e.getKey(), BigDecimal.ZERO, e.getValue());
            }
        }
    }

    /**
     * 单条扣减的快速路径: 一条合并 SQL 完成批次扣减、材料总库存更新与流水写入(见 {@link StockLedgerMapper#decreaseAndRecord}),
     * 语义与通用路径完全一致(条件扣减、balance_after、amount 四舍五入两位), 只是把 3 次往返合并为 1 次,
     * 缩短热点行锁持有时间。
     */
    private List<StockTransaction> postSingleDecrease(StockDocument doc, String txnType, Posting p, LocalDate today) {
        if (p.getQty() == null || p.getQty().signum() <= 0) {
            throw BizException.badRequest("数量必须大于 0");
        }
        String zeroStatus;
        List<String> statuses;
        LocalDate notExpiredOn = null;
        switch (txnType) {
            case StockConst.TXN_OUT -> {
                zeroStatus = StockConst.BATCH_DEPLETED;
                statuses = OUT_STATUSES;
                notExpiredOn = today;
            }
            case StockConst.TXN_SCRAP -> {
                zeroStatus = StockConst.BATCH_SCRAPPED;
                statuses = SCRAP_STATUSES;
            }
            case StockConst.TXN_ADJUST -> {
                zeroStatus = StockConst.BATCH_DEPLETED;
                statuses = SCRAP_STATUSES;
            }
            default -> throw new IllegalStateException("不支持扣减的事务类型: " + txnType);
        }
        BigDecimal signedQty = p.isSignedNegative() ? p.getQty().negate() : p.getQty();
        StockTransaction t = baseTxn(doc, txnType);
        if (p.getUserId() != null) t.setUserId(p.getUserId());
        if (p.getProjectNo() != null) t.setProjectNo(p.getProjectNo());
        if (p.getCourseCode() != null) t.setCourseCode(p.getCourseCode());
        if (p.getSemesterCode() != null) t.setSemesterCode(p.getSemesterCode());
        if (p.getUsage() != null) t.setUsage(p.getUsage());
        t.setRefTxnId(p.getRefTxnId());
        t.setRemark(p.getRemark());

        TxnRow row = ledgerMapper.decreaseAndRecord(p.getBatchId(), p.getQty(), signedQty, p.getUnitPrice(),
                zeroStatus, statuses, notExpiredOn, t);
        if (row == null) {
            if (p.isAutoAllocated()) {
                throw new StaleAllocationException(p.getBatchId());
            }
            throw diagnoseDecreaseFailure(txnType, p, today);
        }
        t.setId(row.getId());
        t.setBatchId(row.getBatchId());
        t.setItemId(row.getItemId());
        t.setCategoryId(row.getCategoryId());
        t.setQty(signedQty);
        t.setUnitPrice(row.getUnitPrice());
        t.setAmount(row.getAmount());
        t.setBalanceAfter(row.getBalanceAfter());
        return List.of(t);
    }

    public static BigDecimal amount(BigDecimal qty, BigDecimal unitPrice) {
        BigDecimal p = unitPrice == null ? BigDecimal.ZERO : unitPrice;
        return qty.multiply(p).setScale(2, RoundingMode.HALF_UP);
    }

    private BatchMoveRow decrease(String txnType, Posting p, LocalDate today) {
        return switch (txnType) {
            case StockConst.TXN_OUT -> ledgerMapper.decrease(p.getBatchId(), p.getQty(), StockConst.BATCH_DEPLETED, OUT_STATUSES, today);
            case StockConst.TXN_SCRAP -> ledgerMapper.decrease(p.getBatchId(), p.getQty(), StockConst.BATCH_SCRAPPED, SCRAP_STATUSES, null);
            case StockConst.TXN_ADJUST -> ledgerMapper.decrease(p.getBatchId(), p.getQty(), StockConst.BATCH_DEPLETED, SCRAP_STATUSES, null);
            default -> throw new IllegalStateException("不支持扣减的事务类型: " + txnType);
        };
    }

    /** 仅在失败路径上查询一次批次, 区分"批次不可用(4003)"与"库存不足(4001)"以便前端提示。 */
    private BizException diagnoseDecreaseFailure(String txnType, Posting p, LocalDate today) {
        StockBatch b = batchMapper.selectById(p.getBatchId());
        if (b == null) {
            return BizException.notFound("批次");
        }
        boolean statusOk = StockConst.TXN_OUT.equals(txnType)
                ? OUT_STATUSES.contains(b.getStatus())
                : SCRAP_STATUSES.contains(b.getStatus());
        if (StockConst.BATCH_DEPLETED.equals(b.getStatus())) {
            // 已耗尽批次对用户而言就是库存不足(并发下被别人领完), 返回 4001 便于前端统一提示"刷新后重试"
            return new BizException(ErrorCode.STOCK_INSUFFICIENT, "批次 " + b.getBatchCode() + " 库存不足(已耗尽)");
        }
        if (!statusOk) {
            return new BizException(ErrorCode.BATCH_UNAVAILABLE, "批次 " + b.getBatchCode() + " 不可用(状态 " + b.getStatus() + ")");
        }
        if (StockConst.TXN_OUT.equals(txnType) && b.getExpireDate() != null && b.getExpireDate().isBefore(today)) {
            return new BizException(ErrorCode.BATCH_UNAVAILABLE, "批次 " + b.getBatchCode() + " 已过期(" + b.getExpireDate() + ")");
        }
        return new BizException(ErrorCode.STOCK_INSUFFICIENT,
                "批次 " + b.getBatchCode() + " 库存不足: 当前 " + b.getQuantity().stripTrailingZeros().toPlainString()
                        + ", 需要 " + p.getQty().stripTrailingZeros().toPlainString());
    }

    /** 按 itemId 升序(TreeMap)增量更新材料总库存。 */
    private void applyItemDeltas(Map<Long, BigDecimal> itemDelta) {
        for (Map.Entry<Long, BigDecimal> e : itemDelta.entrySet()) {
            if (e.getValue().signum() == 0) continue;
            if (ledgerMapper.addItemStock(e.getKey(), e.getValue()) != 1) {
                throw BizException.notFound("材料(ID " + e.getKey() + ")");
            }
        }
    }

    private static StockTransaction baseTxn(StockDocument doc, String txnType) {
        StockTransaction t = new StockTransaction();
        t.setDocId(doc.getId());
        t.setTxnType(txnType);
        t.setUserId(doc.getApplicantId());
        t.setProjectNo(doc.getProjectNo());
        t.setCourseCode(doc.getCourseCode());
        t.setSemesterCode(doc.getSemesterCode());
        t.setUsage(doc.getUsage());
        t.setReturnedQty(BigDecimal.ZERO);
        return t;
    }
}
