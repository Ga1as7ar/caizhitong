package com.caizhitong.module.stock.support;

import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.Project;
import com.caizhitong.domain.entity.StockBatch;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/** 库存业务所需的基础资料只读查询(轻量列, 不触发 ext 等大字段)。 */
@Mapper
public interface StockRefMapper {

    @Select("""
            SELECT id, project_no, name, course_code, owner_id, enabled
              FROM project WHERE project_no = #{projectNo} AND deleted = 0
            """)
    Project selectProject(@Param("projectNo") String projectNo);

    /** 当前学期: 优先 is_current, 否则今天落在区间内的(最近开始的)。 */
    @Select("""
            SELECT code FROM semester
             WHERE is_current OR (start_date <= #{today} AND end_date >= #{today})
             ORDER BY is_current DESC, start_date DESC LIMIT 1
            """)
    String selectCurrentSemesterCode(@Param("today") LocalDate today);

    @Select("SELECT count(*) > 0 FROM semester WHERE code = #{code}")
    boolean semesterExists(@Param("code") String code);

    @Select("SELECT monthly_quota FROM sys_user WHERE id = #{userId}")
    BigDecimal selectUserQuota(@Param("userId") Long userId);

    /**
     * 本月已领金额 = OUT 金额 - RETURN 金额(按事务归属人)。
     * 读取由 {@code StockLedgerService} 在记账事务内增量维护的 user_month_usage 聚合行(O(1)),
     * 避免随流水增长的 SUM 扫描; 口径与按 stock_transaction 实时 SUM 完全一致(见 V21 迁移)。
     */
    @Select("""
            SELECT COALESCE((SELECT out_amount - return_amount FROM user_month_usage
                              WHERE user_id = #{userId}
                                AND month = (date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai'))::date), 0)
            """)
    BigDecimal selectMonthUsed(@Param("userId") Long userId);

    /** 个人限额(可空) + 本月已用, 一次往返。 */
    @Select("""
            SELECT u.monthly_quota AS quota,
                   COALESCE((SELECT m.out_amount - m.return_amount FROM user_month_usage m
                              WHERE m.user_id = u.id
                                AND m.month = (date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai'))::date), 0) AS used
              FROM sys_user u WHERE u.id = #{userId}
            """)
    QuotaRow selectQuotaRow(@Param("userId") Long userId);

    @lombok.Data
    class QuotaRow {
        private BigDecimal quota;
        private BigDecimal used;
    }

    /** 同一学生的领用串行化(事务级 advisory lock, 提交/回滚自动释放), 保证并发下月度限额校验严格。 */
    @Select("SELECT 1 FROM (SELECT pg_advisory_xact_lock(20, CAST(#{userId} % 2147483647 AS INT))) x")
    @org.apache.ibatis.annotations.Options(flushCache = org.apache.ibatis.annotations.Options.FlushCachePolicy.TRUE, useCache = false)
    Integer lockUserQuota(@Param("userId") Long userId);

    @Select("""
            <script>
            SELECT id, category_id, code, name, unit, unit_price, location, enabled
              FROM material_item WHERE deleted = 0 AND id IN
            <foreach collection="ids" item="x" open="(" separator="," close=")">#{x}</foreach>
            </script>
            """)
    List<MaterialItem> selectItems(@Param("ids") Collection<Long> ids);

    @Select("""
            <script>
            SELECT id, category_id, code, name, unit, unit_price, location, enabled
              FROM material_item WHERE deleted = 0 AND code IN
            <foreach collection="codes" item="x" open="(" separator="," close=")">#{x}</foreach>
            </script>
            """)
    List<MaterialItem> selectItemsByCodes(@Param("codes") Collection<String> codes);

    @Select("""
            <script>
            SELECT id, name FROM supplier WHERE deleted = 0 AND name IN
            <foreach collection="names" item="x" open="(" separator="," close=")">#{x}</foreach>
            </script>
            """)
    List<com.caizhitong.domain.entity.Supplier> selectSuppliersByNames(@Param("names") Collection<String> names);

    @Select("SELECT count(*) > 0 FROM supplier WHERE id = #{id} AND deleted = 0")
    boolean supplierExists(@Param("id") Long id);

    @Select("""
            <script>
            SELECT id, item_id, batch_code, quantity, unit_price, expire_date, status
              FROM stock_batch WHERE id IN
            <foreach collection="ids" item="x" open="(" separator="," close=")">#{x}</foreach>
            </script>
            """)
    List<StockBatch> selectBatches(@Param("ids") Collection<Long> ids);

    @Select("SELECT id, item_id, batch_code, status FROM stock_batch WHERE batch_code = #{code}")
    StockBatch selectBatchByCode(@Param("code") String code);

    /** 按条码匹配(可能多批次共用厂商码): ACTIVE 优先, FEFO 次序。 */
    @Select("""
            SELECT id, item_id, batch_code, status FROM stock_batch WHERE barcode = #{code}
             ORDER BY (status = 'ACTIVE') DESC, expire_date NULLS LAST, id LIMIT 20
            """)
    List<StockBatch> selectBatchesByBarcode(@Param("code") String code);

    @Select("SELECT id FROM material_item WHERE code = #{code} AND deleted = 0")
    Long selectItemIdByCode(@Param("code") String code);

    @Select("SELECT id, path FROM material_category WHERE id = #{id} AND deleted = 0")
    com.caizhitong.domain.entity.MaterialCategory selectCategory(@Param("id") Long id);

    @Select("SELECT role FROM sys_user WHERE id = #{userId}")
    String selectUserRole(@Param("userId") Long userId);

    /** 锁定单据头(审批/撤回状态流转串行化)。 */
    @Select("SELECT id FROM stock_document WHERE id = #{id} FOR UPDATE")
    @org.apache.ibatis.annotations.Options(flushCache = org.apache.ibatis.annotations.Options.FlushCachePolicy.TRUE, useCache = false)
    Long lockDocId(@Param("id") Long id);

    @Select("SELECT owner_id FROM project WHERE project_no = #{projectNo} AND deleted = 0")
    Long selectProjectOwner(@Param("projectNo") String projectNo);

    @Select("""
            <script>
            SELECT id, doc_id, batch_id, item_id, txn_type, qty, unit_price, returned_qty, user_id, project_no,
                   course_code, semester_code, usage
              FROM stock_transaction WHERE id IN
            <foreach collection="ids" item="x" open="(" separator="," close=")">#{x}</foreach>
            </script>
            """)
    List<com.caizhitong.domain.entity.StockTransaction> selectTxns(@Param("ids") Collection<Long> ids);
}
