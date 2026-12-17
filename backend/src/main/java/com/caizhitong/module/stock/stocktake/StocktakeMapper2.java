package com.caizhitong.module.stock.stocktake;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 盘点专用 SQL。 */
@Mapper
public interface StocktakeMapper2 {

    /** 快照范围内 ACTIVE 批次(categoryPath 为空=全库; 否则 material_category.path 前缀匹配, 含子树)。 */
    @Insert("""
            <script>
            INSERT INTO stocktake_line (stocktake_id, batch_id, item_id, book_qty)
            SELECT #{stId}, b.id, b.item_id, b.quantity
              FROM stock_batch b
              JOIN material_item i ON i.id = b.item_id AND i.deleted = 0
              <if test="categoryPath != null">JOIN material_category c ON c.id = i.category_id AND c.path LIKE #{categoryPath}</if>
             WHERE b.status = 'ACTIVE'
             ORDER BY b.id
            </script>
            """)
    int snapshot(@Param("stId") Long stocktakeId, @Param("categoryPath") String categoryPathLike);

    @Select("SELECT status FROM stocktake WHERE id = #{id} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    String lockStatus(@Param("id") Long id);

    @Update("""
            UPDATE stocktake_line SET actual_qty = #{actual}, diff_qty = #{actual} - book_qty,
                   checked_by = #{userId}, checked_at = now(), remark = COALESCE(#{remark}, remark)
             WHERE id = #{lineId} AND stocktake_id = #{stId}
            """)
    int updateLine(@Param("stId") Long stId, @Param("lineId") Long lineId, @Param("actual") BigDecimal actual,
                   @Param("userId") Long userId, @Param("remark") String remark);

    @Select("SELECT id FROM stocktake_line WHERE stocktake_id = #{stId} AND batch_id = #{batchId}")
    Long selectLineIdByBatch(@Param("stId") Long stId, @Param("batchId") Long batchId);

    /** 已盘行 + 批次当前账面数(complete 时以当前账面为基准计算调整量)。 */
    @Select("""
            SELECT l.id AS line_id, l.batch_id, l.actual_qty, l.book_qty, b.quantity AS current_qty, b.status
              FROM stocktake_line l JOIN stock_batch b ON b.id = l.batch_id
             WHERE l.stocktake_id = #{stId} AND l.actual_qty IS NOT NULL
             ORDER BY l.batch_id
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    List<Map<String, Object>> selectCheckedLines(@Param("stId") Long stId);

    @Update("UPDATE stocktake SET status = #{status}, adjust_doc_id = #{docId}, finished_at = now() WHERE id = #{id}")
    int finish(@Param("id") Long id, @Param("status") String status, @Param("docId") Long docId);
}
