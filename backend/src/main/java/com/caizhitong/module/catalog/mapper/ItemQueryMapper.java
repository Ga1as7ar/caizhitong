package com.caizhitong.module.catalog.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.caizhitong.domain.query.ViewQueryMapper;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 材料分页/批次查询。列与 FROM 子句直接复用 {@link ViewQueryMapper#ITEM_COLUMNS} 等常量,
 * 保证与共享读模型字段口径完全一致(单条 SQL 分页, 无 N+1)。
 * 列常量中含 '<' 等 XML 特殊字符, 因此以 ${} 参数注入而非拼进 &lt;script&gt;。
 */
@Mapper
public interface ItemQueryMapper {

    /** 低库存判定表达式(与 ITEM_COLUMNS 中 low_stock 一致)。 */
    String LOW_STOCK_EXPR = "(COALESCE(i.safe_stock, c.safe_stock) IS NOT NULL AND i.total_stock < COALESCE(i.safe_stock, c.safe_stock))";

    @Select("""
            <script>
            SELECT ${cols} ${from}
            WHERE i.deleted = 0
            <if test="pathPrefix != null"> AND c.path LIKE #{pathPrefix} </if>
            <if test="kw != null">
              AND (i.name ILIKE #{kw} OR i.code ILIKE #{kw} OR i.brand ILIKE #{kw} OR i.model ILIKE #{kw})
            </if>
            <if test="lowStock"> AND ${lowExpr} </if>
            <if test="enabled != null"> AND i.enabled = #{enabled} </if>
            ORDER BY i.id DESC
            </script>
            """)
    IPage<ItemVO> pageRaw(IPage<ItemVO> page, @Param("cols") String cols, @Param("from") String from,
                          @Param("lowExpr") String lowExpr, @Param("pathPrefix") String pathPrefix,
                          @Param("kw") String keyword, @Param("lowStock") boolean lowStock,
                          @Param("enabled") Boolean enabled);

    default IPage<ItemVO> page(IPage<ItemVO> page, String pathPrefix, String keyword, boolean lowStock, Boolean enabled) {
        return pageRaw(page, ViewQueryMapper.ITEM_COLUMNS, ViewQueryMapper.ITEM_FROM, LOW_STOCK_EXPR,
                pathPrefix, keyword, lowStock, enabled);
    }

    @Select("""
            SELECT ${cols} ${from}
            WHERE b.item_id = #{itemId}
            ORDER BY (b.status = 'ACTIVE') DESC, b.expire_date NULLS LAST, b.id
            """)
    List<BatchVO> batchesOfItemRaw(@Param("itemId") Long itemId, @Param("cols") String cols, @Param("from") String from);

    /** 某材料全部批次: ACTIVE 在前, 按 FEFO 排序。 */
    default List<BatchVO> batchesOfItem(Long itemId) {
        return batchesOfItemRaw(itemId, ViewQueryMapper.BATCH_COLUMNS, ViewQueryMapper.BATCH_FROM);
    }

    /** 材料是否有批次或库存事务(删除/改编码前检查)。 */
    @Select("""
            SELECT EXISTS (SELECT 1 FROM stock_batch WHERE item_id = #{itemId})
                OR EXISTS (SELECT 1 FROM stock_transaction WHERE item_id = #{itemId})
            """)
    boolean hasStockRecords(@Param("itemId") Long itemId);

    /**
     * 原子预留 n 个物料编码流水号(与 DocNoGenerator.itemCode 共用 doc_sequence 中 prefix='M', seq_date=1970-01-01 的序列),
     * 返回预留区间的最大值; 区间为 [ret-n+1, ret]。批量导入时一条 SQL 预留, 避免逐行取号。
     */
    @Select("""
            INSERT INTO doc_sequence (prefix, seq_date, value) VALUES ('M', DATE '1970-01-01', #{n})
            ON CONFLICT (prefix, seq_date) DO UPDATE SET value = doc_sequence.value + #{n}
            RETURNING value
            """)
    long reserveItemCodes(@Param("n") int n);
}
