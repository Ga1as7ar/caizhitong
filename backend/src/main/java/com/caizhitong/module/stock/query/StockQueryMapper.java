package com.caizhitong.module.stock.query;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.DocVO;
import com.caizhitong.module.stock.dto.StocktakeLineVO;
import com.caizhitong.module.stock.dto.StocktakeVO;
import com.caizhitong.module.stock.dto.TxnVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 库存模块读模型: 每个查询一条 JOIN SQL 直接映射 VO, 禁止 N+1。
 * 所有 ${} 引用的都是本类常量片段, 用户输入一律走 #{} 绑定。
 */
@Mapper
public interface StockQueryMapper {

    String TXN_COLS = """
            t.id, t.doc_id, d.doc_no, t.batch_id, b.batch_code, t.item_id, i.code AS item_code, i.name AS item_name,
            i.unit, t.category_id, t.txn_type, t.qty, t.unit_price, t.amount, t.balance_after, t.user_id,
            u.name AS user_name, t.project_no, t.course_code, t.semester_code, t.usage, t.ref_txn_id, t.returned_qty,
            CASE WHEN t.txn_type = 'OUT' THEN t.qty - t.returned_qty END AS returnable_qty, t.remark, t.create_time
            """;

    String TXN_FROM = """
            FROM stock_transaction t
            JOIN stock_document d ON d.id = t.doc_id
            JOIN stock_batch b ON b.id = t.batch_id
            JOIN material_item i ON i.id = t.item_id
            JOIN sys_user u ON u.id = t.user_id
            """;

    String DOC_COLS = """
            d.id, d.doc_no, d.doc_type, d.status, d.applicant_id, ua.name AS applicant_name, d.approver_id,
            up.name AS approver_name, d.approved_at, d.approve_comment, d.project_no, d.course_code, d.semester_code,
            d.usage, d.source, d.total_qty, d.total_amount, d.supplier_id, s.name AS supplier_name, d.ref_doc_id,
            d.attachments, d.remark, d.created_at
            """;

    String DOC_FROM = """
            FROM stock_document d
            JOIN sys_user ua ON ua.id = d.applicant_id
            LEFT JOIN sys_user up ON up.id = d.approver_id
            LEFT JOIN supplier s ON s.id = d.supplier_id
            """;

    // ------------------------------------------------------------------ 事务流水

    @Select("""
            <script>
            SELECT ${cols} ${tables}
            <where>
              <if test="userId != null">AND t.user_id = #{userId}</if>
              <if test="txnType != null">AND t.txn_type = #{txnType}</if>
              <if test="itemId != null">AND t.item_id = #{itemId}</if>
              <if test="projectNo != null">AND t.project_no = #{projectNo}</if>
              <if test="semesterCode != null">AND t.semester_code = #{semesterCode}</if>
              <if test="from != null">AND t.create_time &gt;= #{from}</if>
              <if test="to != null">AND t.create_time &lt; #{to}</if>
            </where>
            ORDER BY t.create_time DESC, t.id DESC
            </script>
            """)
    IPage<TxnVO> selectTxnPageRaw(Page<TxnVO> page, @Param("cols") String cols, @Param("tables") String tables,
                                  @Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                  @Param("userId") Long userId, @Param("txnType") String txnType,
                                  @Param("itemId") Long itemId, @Param("projectNo") String projectNo,
                                  @Param("semesterCode") String semesterCode);

    default IPage<TxnVO> selectTxnPage(Page<TxnVO> page, OffsetDateTime from, OffsetDateTime to, Long userId,
                                       String txnType, Long itemId, String projectNo, String semesterCode) {
        // 计数走单表(过滤条件全部在 t 上, 且 JOIN 均为外键一对一), 避免分页插件对 4 表 JOIN 做 COUNT
        page.setCountId("com.caizhitong.module.stock.query.StockQueryMapper.selectTxnCount");
        return selectTxnPageRaw(page, TXN_COLS, TXN_FROM, from, to, userId, txnType, itemId, projectNo, semesterCode);
    }

    /** {@link #selectTxnPage} 的计数语句(仅 stock_transaction 单表, 走 idx_txn_user_time 等索引)。 */
    @Select("""
            <script>
            SELECT count(*) FROM stock_transaction t
            <where>
              <if test="userId != null">AND t.user_id = #{userId}</if>
              <if test="txnType != null">AND t.txn_type = #{txnType}</if>
              <if test="itemId != null">AND t.item_id = #{itemId}</if>
              <if test="projectNo != null">AND t.project_no = #{projectNo}</if>
              <if test="semesterCode != null">AND t.semester_code = #{semesterCode}</if>
              <if test="from != null">AND t.create_time &gt;= #{from}</if>
              <if test="to != null">AND t.create_time &lt; #{to}</if>
            </where>
            </script>
            """)
    Long selectTxnCount(@Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                        @Param("userId") Long userId, @Param("txnType") String txnType,
                        @Param("itemId") Long itemId, @Param("projectNo") String projectNo,
                        @Param("semesterCode") String semesterCode);

    default IPage<TxnVO> selectReturnable(Page<TxnVO> page, Long userId, String kw) {
        return selectReturnableRaw(page, userId, kw, TXN_COLS, TXN_FROM);
    }

    default IPage<DocVO> selectDocPage(Page<DocVO> page, Long applicantId, String docType, String status,
                                       String projectNo, OffsetDateTime from, OffsetDateTime to, String kw,
                                       boolean approverScope, Long teacherId) {
        // 关键字匹配申请人姓名改写为 applicant_id = ANY(ARRAY(子查询)): 子查询先求值为常量数组, 4 个条件均可走
        // 三元组/B-Tree 索引做 BitmapOr(IN 子查询会阻止 BitmapOr 退化为全表扫描, 实测 1.4s → 25ms),
        // 不再需要先 JOIN sys_user 再逐行过滤; 计数也因此可以只查 stock_document 单表
        if (!approverScope) {
            page.setCountId("com.caizhitong.module.stock.query.StockQueryMapper.selectDocCount");
        }
        return selectDocPageRaw(page, DOC_COLS, DOC_FROM, applicantId, docType, status, projectNo, from, to, kw,
                approverScope, teacherId);
    }

    default IPage<StocktakeVO> selectStocktakePage(Page<StocktakeVO> page, String status) {
        return selectStocktakePageRaw(page, status, ST_COLS);
    }

    default com.caizhitong.module.stock.dto.StocktakeDetailVO selectStocktake(Long id) {
        return selectStocktakeRaw(id, ST_COLS);
    }

    @Select("SELECT ${cols} ${tables} WHERE t.doc_id = #{docId} ORDER BY t.id")
    List<TxnVO> selectTxnsByDocRaw(@Param("docId") Long docId, @Param("cols") String cols, @Param("tables") String tables);

    default List<TxnVO> selectTxnsByDoc(Long docId) {
        return selectTxnsByDocRaw(docId, TXN_COLS, TXN_FROM);
    }

    @Select("""
            <script>
            SELECT ${cols} ${tables} WHERE t.batch_id = #{batchId}
            <if test="userId != null">AND t.user_id = #{userId}</if>
            ORDER BY t.create_time DESC, t.id DESC LIMIT 1000
            </script>
            """)
    List<TxnVO> selectTxnsByBatchRaw(@Param("batchId") Long batchId, @Param("userId") Long userId,
                                     @Param("cols") String cols, @Param("tables") String tables);

    default List<TxnVO> selectTxnsByBatch(Long batchId, Long userId) {
        return selectTxnsByBatchRaw(batchId, userId, TXN_COLS, TXN_FROM);
    }

    /** 可归还领用事务(本人 OUT 且 qty > returned_qty)。走部分索引 idx_txn_returnable。 */
    @Select("""
            <script>
            SELECT ${cols} ${tables}
            WHERE t.user_id = #{userId} AND t.txn_type = 'OUT' AND t.qty &gt; t.returned_qty
            <if test="kw != null">AND (i.name ILIKE #{kw} OR i.code ILIKE #{kw} OR d.doc_no ILIKE #{kw} OR b.batch_code ILIKE #{kw})</if>
            ORDER BY t.create_time DESC, t.id DESC
            </script>
            """)
    IPage<TxnVO> selectReturnableRaw(Page<TxnVO> page, @Param("userId") Long userId, @Param("kw") String kw,
                                     @Param("cols") String cols, @Param("tables") String tables);

    // ------------------------------------------------------------------ 单据

    @Select("""
            <script>
            SELECT ${cols} ${tables}
            <if test="approverScope">LEFT JOIN project p ON p.project_no = d.project_no AND p.deleted = 0</if>
            <where>
              <if test="applicantId != null">AND d.applicant_id = #{applicantId}</if>
              <if test="docType != null">AND d.doc_type = #{docType}</if>
              <if test="status != null">AND d.status = #{status}</if>
              <if test="projectNo != null">AND d.project_no = #{projectNo}</if>
              <if test="from != null">AND d.created_at &gt;= #{from}</if>
              <if test="to != null">AND d.created_at &lt; #{to}</if>
              <if test="kw != null">AND (d.doc_no ILIKE #{kw} OR d.usage ILIKE #{kw} OR d.remark ILIKE #{kw}
                  OR d.applicant_id = ANY(ARRAY(SELECT id FROM sys_user WHERE name ILIKE #{kw})))</if>
              <if test="approverScope and teacherId != null">AND (p.owner_id = #{teacherId} OR p.owner_id IS NULL)</if>
            </where>
            ORDER BY d.created_at DESC, d.id DESC
            </script>
            """)
    IPage<DocVO> selectDocPageRaw(Page<DocVO> page, @Param("cols") String cols, @Param("tables") String tables,
                                  @Param("applicantId") Long applicantId, @Param("docType") String docType,
                                  @Param("status") String status, @Param("projectNo") String projectNo,
                                  @Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                                  @Param("kw") String kw, @Param("approverScope") boolean approverScope,
                                  @Param("teacherId") Long teacherId);

    /** {@link #selectDocPage} 的单表计数(非审批范围时; JOIN 均为外键/LEFT JOIN, 不影响行数)。 */
    @Select("""
            <script>
            SELECT count(*) FROM stock_document d
            <where>
              <if test="applicantId != null">AND d.applicant_id = #{applicantId}</if>
              <if test="docType != null">AND d.doc_type = #{docType}</if>
              <if test="status != null">AND d.status = #{status}</if>
              <if test="projectNo != null">AND d.project_no = #{projectNo}</if>
              <if test="from != null">AND d.created_at &gt;= #{from}</if>
              <if test="to != null">AND d.created_at &lt; #{to}</if>
              <if test="kw != null">AND (d.doc_no ILIKE #{kw} OR d.usage ILIKE #{kw} OR d.remark ILIKE #{kw}
                  OR d.applicant_id = ANY(ARRAY(SELECT id FROM sys_user WHERE name ILIKE #{kw})))</if>
            </where>
            </script>
            """)
    Long selectDocCount(@Param("applicantId") Long applicantId, @Param("docType") String docType,
                        @Param("status") String status, @Param("projectNo") String projectNo,
                        @Param("from") OffsetDateTime from, @Param("to") OffsetDateTime to,
                        @Param("kw") String kw);

    @Select("SELECT ${cols}, d.payload ${tables} WHERE d.id = #{id}")
    DocDetailVO selectDocRaw(@Param("id") Long id, @Param("cols") String cols, @Param("tables") String tables);

    default DocDetailVO selectDoc(Long id) {
        return selectDocRaw(id, DOC_COLS, DOC_FROM);
    }

    // ------------------------------------------------------------------ 批次

    @Select("""
            <script>
            SELECT b.id, b.item_id, i.code AS item_code, i.name AS item_name, i.unit, b.batch_code, b.barcode,
                   b.quantity, b.initial_quantity, b.unit_price, b.production_date, b.expire_date, b.location,
                   b.supplier_id, s.name AS supplier_name, b.status, b.created_at
            FROM stock_batch b
            JOIN material_item i ON i.id = b.item_id
            LEFT JOIN supplier s ON s.id = b.supplier_id
            <where>
              <if test="itemId != null">AND b.item_id = #{itemId}</if>
              <if test="status != null">AND b.status = #{status}</if>
              <if test="expireBefore != null">AND b.expire_date &lt;= #{expireBefore}</if>
              <if test="kw != null">AND (b.batch_code ILIKE #{kw} OR b.barcode ILIKE #{kw} OR i.name ILIKE #{kw} OR i.code ILIKE #{kw})</if>
            </where>
            ORDER BY b.id DESC
            </script>
            """)
    IPage<BatchVO> selectBatchPage(Page<BatchVO> page, @Param("itemId") Long itemId, @Param("status") String status,
                                   @Param("expireBefore") LocalDate expireBefore, @Param("kw") String kw);

    // ------------------------------------------------------------------ 盘点

    String ST_COLS = """
            s.id, s.stocktake_no, s.title, s.status, s.category_id, c.name AS category_name, u.name AS creator_name,
            COALESCE(agg.total_lines, 0) AS total_lines, COALESCE(agg.checked_lines, 0) AS checked_lines,
            COALESCE(agg.diff_lines, 0) AS diff_lines, s.adjust_doc_id, s.remark, s.created_at, s.finished_at
            FROM stocktake s
            JOIN sys_user u ON u.id = s.creator_id
            LEFT JOIN material_category c ON c.id = s.category_id
            LEFT JOIN LATERAL (
                SELECT count(*) AS total_lines, count(l.actual_qty) AS checked_lines,
                       count(*) FILTER (WHERE l.diff_qty != 0) AS diff_lines
                FROM stocktake_line l WHERE l.stocktake_id = s.id) agg ON TRUE
            """;

    @Select("""
            <script>
            SELECT ${cols}
            <where><if test="status != null">s.status = #{status}</if></where>
            ORDER BY s.created_at DESC, s.id DESC
            </script>
            """)
    IPage<StocktakeVO> selectStocktakePageRaw(Page<StocktakeVO> page, @Param("status") String status, @Param("cols") String cols);

    @Select("<script>SELECT ${cols} WHERE s.id = #{id}</script>")
    com.caizhitong.module.stock.dto.StocktakeDetailVO selectStocktakeRaw(@Param("id") Long id, @Param("cols") String cols);

    @Select("""
            <script>
            SELECT l.id, l.batch_id, b.batch_code, l.item_id, i.code AS item_code, i.name AS item_name, i.unit,
                   b.location, l.book_qty, l.actual_qty, l.diff_qty, l.checked_by, cu.name AS checked_by_name,
                   l.checked_at, l.remark
            FROM stocktake_line l
            JOIN stock_batch b ON b.id = l.batch_id
            JOIN material_item i ON i.id = l.item_id
            LEFT JOIN sys_user cu ON cu.id = l.checked_by
            WHERE l.stocktake_id = #{stId}
            <if test="lineId != null">AND l.id = #{lineId}</if>
            ORDER BY i.code, b.expire_date NULLS LAST, l.id
            </script>
            """)
    List<StocktakeLineVO> selectStocktakeLines(@Param("stId") Long stocktakeId, @Param("lineId") Long lineId);
}
