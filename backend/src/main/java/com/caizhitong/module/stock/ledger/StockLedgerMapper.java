package com.caizhitong.module.stock.ledger;

import com.caizhitong.domain.entity.StockBatch;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * 库存记账 SQL。所有改数量的语句都是"条件更新 + RETURNING", 不做先查后改, 由数据库行锁保证并发正确。
 * 注意: UPDATE ... RETURNING 通过 @Select 执行, 必须 flushCache=TRUE + useCache=false,
 * 否则同一 SqlSession 内参数相同的第二次调用会命中 MyBatis 一级缓存而不执行 SQL。
 */
@Mapper
public interface StockLedgerMapper {

    /**
     * 扣减批次: 仅当状态在允许集合内且结存足够时成功; 扣到 0 时状态改为 zeroStatus(DEPLETED / SCRAPPED)。
     * notExpiredOn 非空时额外要求未过期(领用)。返回 null 表示条件不满足(库存不足或批次不可用)。
     */
    @Select("""
            <script>
            UPDATE stock_batch b
               SET quantity = b.quantity - #{qty},
                   status = CASE WHEN b.quantity - #{qty} = 0 THEN #{zeroStatus} ELSE b.status END,
                   version = b.version + 1, updated_at = now()
              FROM material_item i
             WHERE b.id = #{batchId} AND i.id = b.item_id
               AND b.quantity >= #{qty}
               AND b.status IN <foreach collection="statuses" item="s" open="(" separator="," close=")">#{s}</foreach>
               <if test="notExpiredOn != null">AND (b.expire_date IS NULL OR b.expire_date >= #{notExpiredOn})</if>
            RETURNING b.id AS batch_id, b.item_id, i.category_id, b.quantity AS balance_after, b.unit_price
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    BatchMoveRow decrease(@Param("batchId") Long batchId, @Param("qty") BigDecimal qty,
                          @Param("zeroStatus") String zeroStatus, @Param("statuses") Collection<String> statuses,
                          @Param("notExpiredOn") LocalDate notExpiredOn);

    /**
     * 单批次扣减的合并语句: 一条 SQL 内完成 批次条件扣减 → 材料总库存增量更新 → 写入流水。
     * 热点行(批次/材料)的行锁从本语句开始持有到提交, 合并后锁持有期间只剩一次网络往返 + COMMIT,
     * 是高并发扫码领用的关键优化。条件不满足(库存不足/批次不可用)时不插入任何行, 返回 null。
     * 仅用于"单条记账指令"的场景, 多批次时仍按 batchId→itemId 全局顺序逐条加锁以防死锁。
     */
    @Select("""
            <script>
            WITH b AS (
                UPDATE stock_batch b
                   SET quantity = b.quantity - #{qty},
                       status = CASE WHEN b.quantity - #{qty} = 0 THEN #{zeroStatus} ELSE b.status END,
                       version = b.version + 1, updated_at = now()
                 WHERE b.id = #{batchId}
                   AND b.quantity &gt;= #{qty}
                   AND b.status IN <foreach collection="statuses" item="s" open="(" separator="," close=")">#{s}</foreach>
                   <if test="notExpiredOn != null">AND (b.expire_date IS NULL OR b.expire_date &gt;= #{notExpiredOn})</if>
                RETURNING b.id, b.item_id, b.quantity, b.unit_price
            ), i AS (
                UPDATE material_item m
                   SET total_stock = m.total_stock - #{qty}, version = m.version + 1, updated_at = now()
                  FROM b WHERE m.id = b.item_id
                RETURNING m.id, m.category_id
            )
            INSERT INTO stock_transaction (doc_id, batch_id, item_id, category_id, txn_type, qty, unit_price, amount,
                                           balance_after, user_id, project_no, course_code, semester_code, usage,
                                           ref_txn_id, returned_qty, remark)
            SELECT #{t.docId}, b.id, b.item_id, i.category_id, #{t.txnType}, #{signedQty},
                   COALESCE(CAST(#{price} AS NUMERIC), b.unit_price),
                   round(#{signedQty} * COALESCE(CAST(#{price} AS NUMERIC), b.unit_price), 2),
                   b.quantity, #{t.userId}, #{t.projectNo}, #{t.courseCode}, #{t.semesterCode}, #{t.usage},
                   #{t.refTxnId}, 0, #{t.remark}
              FROM b JOIN i ON i.id = b.item_id
            RETURNING id, batch_id, item_id, category_id, unit_price, amount, balance_after
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    TxnRow decreaseAndRecord(@Param("batchId") Long batchId, @Param("qty") BigDecimal qty,
                             @Param("signedQty") BigDecimal signedQty, @Param("price") BigDecimal price,
                             @Param("zeroStatus") String zeroStatus, @Param("statuses") Collection<String> statuses,
                             @Param("notExpiredOn") LocalDate notExpiredOn,
                             @Param("t") com.caizhitong.domain.entity.StockTransaction t);

    /** 回加批次(归还/盘盈): DEPLETED 批次恢复 ACTIVE; SCRAPPED 批次不可回加(返回 null)。 */
    @Select("""
            UPDATE stock_batch b
               SET quantity = b.quantity + #{qty},
                   status = CASE WHEN b.status = 'DEPLETED' THEN 'ACTIVE' ELSE b.status END,
                   version = b.version + 1, updated_at = now()
              FROM material_item i
             WHERE b.id = #{batchId} AND i.id = b.item_id
               AND b.status IN ('ACTIVE', 'DEPLETED', 'EXPIRED')
            RETURNING b.id AS batch_id, b.item_id, i.category_id, b.quantity AS balance_after, b.unit_price
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    BatchMoveRow increase(@Param("batchId") Long batchId, @Param("qty") BigDecimal qty);

    /** 材料总库存增量更新(不读改写)。version+1 使并发的材料资料编辑(乐观锁)不会覆盖 total_stock。 */
    @Update("""
            UPDATE material_item SET total_stock = total_stock + #{delta}, version = version + 1, updated_at = now()
             WHERE id = #{itemId}
            """)
    int addItemStock(@Param("itemId") Long itemId, @Param("delta") BigDecimal delta);

    /** 当月领用/归还金额聚合增量 UPSERT(月份口径与 V21 回填一致: Asia/Shanghai 当月 1 日)。 */
    @Insert("""
            INSERT INTO user_month_usage (user_id, month, out_amount, return_amount)
            VALUES (#{userId}, (date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai'))::date, #{outAmount}, #{returnAmount})
            ON CONFLICT (user_id, month) DO UPDATE
               SET out_amount = user_month_usage.out_amount + EXCLUDED.out_amount,
                   return_amount = user_month_usage.return_amount + EXCLUDED.return_amount,
                   updated_at = now()
            """)
    int addMonthUsage(@Param("userId") Long userId, @Param("outAmount") BigDecimal outAmount,
                      @Param("returnAmount") BigDecimal returnAmount);

    /** 条件更新已归还数量, 防超还: 影响 0 行即超出可归还数量(4004)。 */
    @Update("""
            UPDATE stock_transaction SET returned_qty = returned_qty + #{qty}
             WHERE id = #{txnId} AND txn_type = 'OUT' AND qty - returned_qty >= #{qty}
            """)
    int addReturnedQty(@Param("txnId") Long txnId, @Param("qty") BigDecimal qty);

    /** FEFO 候选批次(多材料一次查询): ACTIVE、有余量、未过期; 先到期先出, 无有效期最后, 同到期按入库先后。 */
    @Select("""
            <script>
            SELECT id, item_id, quantity, unit_price, expire_date, batch_code, status
              FROM stock_batch
             WHERE status = 'ACTIVE' AND quantity > 0
               AND (expire_date IS NULL OR expire_date >= #{today})
               AND item_id IN <foreach collection="itemIds" item="x" open="(" separator="," close=")">#{x}</foreach>
             ORDER BY item_id, expire_date NULLS LAST, id
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    List<StockBatch> selectFefoCandidates(@Param("itemIds") Collection<Long> itemIds, @Param("today") LocalDate today);
}
