package com.caizhitong.domain.query;

import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 跨模块共享读模型: 按 ID 批量组装 ItemVO / BatchVO(一次 SQL, 避免 N+1)。
 * 类目物化路径约定: material_category.path = 祖先ID链 + 自身ID, 如根类目 1 -> "/1/", 其子类目 5 -> "/1/5/"。
 */
@Mapper
public interface ViewQueryMapper {

    String ITEM_COLUMNS = """
            i.id, i.category_id, c.name AS category_name,
            (SELECT string_agg(c2.name, '/' ORDER BY c2.level) FROM material_category c2
               WHERE c.path LIKE '%/' || c2.id || '/%') AS category_path,
            i.code, i.name, i.brand, i.model, i.spec, i.unit, i.unit_price,
            COALESCE(i.safe_stock, c.safe_stock) AS safe_stock, i.total_stock,
            (COALESCE(i.safe_stock, c.safe_stock) IS NOT NULL AND i.total_stock < COALESCE(i.safe_stock, c.safe_stock)) AS low_stock,
            i.location, i.supplier_id, s.name AS supplier_name, i.image_file_id, i.manual_file_id,
            i.hazardous, i.enabled, i.ext, i.created_at, i.updated_at
            """;

    String ITEM_FROM = """
            FROM material_item i
            JOIN material_category c ON c.id = i.category_id
            LEFT JOIN supplier s ON s.id = i.supplier_id
            """;

    String BATCH_COLUMNS = """
            b.id, b.item_id, i.code AS item_code, i.name AS item_name, i.unit, b.batch_code, b.barcode,
            b.quantity, b.initial_quantity, b.unit_price, b.production_date, b.expire_date, b.location,
            b.supplier_id, s.name AS supplier_name, b.status, b.created_at
            """;

    String BATCH_FROM = """
            FROM stock_batch b
            JOIN material_item i ON i.id = b.item_id
            LEFT JOIN supplier s ON s.id = b.supplier_id
            """;

    @Select("""
            <script>
            SELECT ${cols} ${from}
            WHERE i.deleted = 0 AND i.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<ItemVO> selectItemViewsRaw(@Param("ids") Collection<Long> ids, @Param("cols") String cols, @Param("from") String from);

    /** 批量查询材料视图(已逻辑删除的不返回)。ids 不能为空。 */
    default List<ItemVO> selectItemViews(Collection<Long> ids) {
        return selectItemViewsRaw(ids, ITEM_COLUMNS, ITEM_FROM);
    }

    @Select("""
            <script>
            SELECT ${cols} ${from}
            WHERE b.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<BatchVO> selectBatchViewsRaw(@Param("ids") Collection<Long> ids, @Param("cols") String cols, @Param("from") String from);

    /** 批量查询批次视图。ids 不能为空。 */
    default List<BatchVO> selectBatchViews(Collection<Long> ids) {
        return selectBatchViewsRaw(ids, BATCH_COLUMNS, BATCH_FROM);
    }

    /** 某材料的可用批次, FEFO(先到期先出, 无有效期排最后, 同到期按入库先后)。 */
    @Select("""
            SELECT b.id, b.item_id, i.code AS item_code, i.name AS item_name, i.unit, b.batch_code, b.barcode,
                   b.quantity, b.initial_quantity, b.unit_price, b.production_date, b.expire_date, b.location,
                   b.supplier_id, s.name AS supplier_name, b.status, b.created_at
            FROM stock_batch b
            JOIN material_item i ON i.id = b.item_id
            LEFT JOIN supplier s ON s.id = b.supplier_id
            WHERE b.item_id = #{itemId} AND b.status = 'ACTIVE' AND b.quantity > 0
              AND (b.expire_date IS NULL OR b.expire_date >= CURRENT_DATE)
            ORDER BY b.expire_date NULLS LAST, b.id
            """)
    List<BatchVO> selectAvailableBatches(@Param("itemId") Long itemId);
}
