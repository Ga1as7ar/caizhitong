package com.caizhitong.module.stock.support;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.module.stock.ledger.StaleAllocationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * 写操作执行器: 编程式事务 + 幂等 + 并发重试。
 * <ul>
 *   <li>幂等: 事务开始前先按 (applicant, key) 查已有单据(快速路径); 并发重复提交时, 后到者在插入单据头时
 *       被唯一索引 uk_doc_idem 阻塞, 待首单提交后抛 DuplicateKeyException —— 此时整个事务已回滚,
 *       在事务外查回首单 ID 返回(首单若回滚则后到者正常执行)。</li>
 *   <li>FEFO 自动分配的批次被并发领走时({@link StaleAllocationException}), 回滚后重新规划, 最多 3 次。</li>
 *   <li>死锁/锁超时(理论上不会发生, 加锁顺序已固定)同样有限次重试。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotentExecutor {
    private static final int MAX_ATTEMPTS = 3;

    private final TransactionTemplate tx;
    private final DocWriter docWriter;

    /**
     * @param applicantId 单据申请人
     * @param idemKey     幂等键(可空)
     * @param work        事务内执行, 返回单据 ID
     * @return 单据 ID(新建或首单)
     */
    public Long execute(Long applicantId, String idemKey, Supplier<Long> work) {
        StockSupport.checkIdempotencyKey(idemKey);
        String key = (idemKey == null || idemKey.isBlank()) ? null : idemKey.trim();
        Long existing = docWriter.findByIdempotencyKey(applicantId, key);
        if (existing != null) {
            return existing;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(s -> work.get());
            } catch (DuplicateKeyException e) {
                Long first = docWriter.findByIdempotencyKey(applicantId, key);
                if (first != null) {
                    return first;
                }
                throw e;
            } catch (StaleAllocationException | CannotAcquireLockException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw new BizException(ErrorCode.STOCK_INSUFFICIENT, "库存不足(并发领用激烈, 请刷新后重试)");
                }
                log.debug("库存记账并发冲突, 第 {} 次重试: {}", attempt, e.getMessage());
            }
        }
    }

    /** 无幂等键的事务执行(审批/报废/入库等)。 */
    public <T> T inTx(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(s -> work.get());
            } catch (StaleAllocationException | CannotAcquireLockException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw new BizException(ErrorCode.STOCK_INSUFFICIENT, "库存不足(并发领用激烈, 请刷新后重试)");
                }
            }
        }
    }
}
