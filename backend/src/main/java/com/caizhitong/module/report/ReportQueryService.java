package com.caizhitong.module.report;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.report.dto.FundRow;
import com.caizhitong.module.report.dto.InventoryLine;
import com.caizhitong.module.report.dto.ReportQuery;
import com.caizhitong.module.report.dto.SummaryRow;
import com.caizhitong.module.report.dto.TxnLine;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 报表数据查询。原则:
 * <ul>
 *   <li>汇总类报表在数据库一次 SQL 完成聚合(GROUP BY + FILTER), RETURN 冲减 OUT, 金额 ROUND(…, 2);</li>
 *   <li>明细类报表用游标流式读取(只读事务 + fetchSize), 回调逐行消费, 不在内存中堆积全量数据;</li>
 *   <li>学期口径: stock_transaction.semester_code = :semesterCode;
 *       semester_code 为空的事务(如报废、盘点调整)按 semester 表的起止日期归入该学期。</li>
 * </ul>
 */
@Service
public class ReportQueryService {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int FETCH_SIZE = 1000;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final NamedParameterJdbcTemplate streaming;
    private final TransactionTemplate readOnlyTx;
    private final SysConfigService sysConfig;

    public ReportQueryService(DataSource dataSource, JdbcTemplate jdbc, PlatformTransactionManager txm,
                              SysConfigService sysConfig) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        JdbcTemplate st = new JdbcTemplate(dataSource);
        st.setFetchSize(FETCH_SIZE);
        this.streaming = new NamedParameterJdbcTemplate(st);
        this.readOnlyTx = new TransactionTemplate(txm);
        this.readOnlyTx.setReadOnly(true);
        this.sysConfig = sysConfig;
    }

    // ------------------------------------------------------------------ 公共过滤条件
    /** 构造 WHERE 片段(以 AND 开头), 别名 t = stock_transaction。 */
    private String txnFilters(ReportQuery q, MapSqlParameterSource ps) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(q.getSemesterCode())) {
            ps.addValue("semesterCode", q.getSemesterCode().trim());
            List<Map<String, Object>> sem = jdbc.queryForList(
                    "SELECT start_date, end_date FROM semester WHERE code = ?", q.getSemesterCode().trim());
            if (sem.isEmpty()) {
                sb.append(" AND t.semester_code = :semesterCode");
            } else {
                LocalDate s = ((java.sql.Date) sem.getFirst().get("start_date")).toLocalDate();
                LocalDate e = ((java.sql.Date) sem.getFirst().get("end_date")).toLocalDate();
                ps.addValue("semStart", s.atStartOfDay(ZONE).toOffsetDateTime());
                ps.addValue("semEnd", e.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
                sb.append(" AND (t.semester_code = :semesterCode OR (t.semester_code IS NULL"
                        + " AND t.create_time >= :semStart AND t.create_time < :semEnd))");
            }
        }
        if (StringUtils.hasText(q.getCourseCode())) {
            ps.addValue("courseCode", q.getCourseCode().trim());
            sb.append(" AND t.course_code = :courseCode");
        }
        if (StringUtils.hasText(q.getProjectNo())) {
            ps.addValue("projectNo", q.getProjectNo().trim());
            sb.append(" AND t.project_no = :projectNo");
        }
        if (q.getCategoryId() != null) {
            ps.addValue("catLike", "%/" + q.getCategoryId() + "/%");
            sb.append(" AND t.category_id IN (SELECT id FROM material_category WHERE path LIKE :catLike)");
        }
        if (q.getUserId() != null) {
            ps.addValue("userId", q.getUserId());
            sb.append(" AND t.user_id = :userId");
        }
        if (q.getFrom() != null) {
            ps.addValue("from", q.getFrom().atStartOfDay(ZONE).toOffsetDateTime());
            sb.append(" AND t.create_time >= :from");
        }
        if (q.getTo() != null) {
            ps.addValue("to", q.getTo().plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
            sb.append(" AND t.create_time < :to");
        }
        if (q.getFrom() != null && q.getTo() != null && q.getFrom().isAfter(q.getTo())) {
            throw BizException.badRequest("开始日期不能晚于结束日期");
        }
        return sb.toString();
    }

    /** 类目完整路径名(大类/子类), c = material_category。 */
    private static final String CATEGORY_PATH_SQL = """
            (SELECT string_agg(c2.name, '/' ORDER BY c2.level) FROM material_category c2
              WHERE c.path LIKE '%/' || c2.id || '/%')""";

    // ------------------------------------------------------------------ 学期耗材汇总
    public List<SummaryRow> semesterSummary(ReportQuery q) {
        MapSqlParameterSource ps = new MapSqlParameterSource();
        String where = txnFilters(q, ps);
        String sql = """
                WITH agg AS (
                  SELECT t.item_id,
                    COALESCE(SUM(t.qty)    FILTER (WHERE t.txn_type = 'OUT'), 0)    AS out_qty,
                    COALESCE(SUM(t.qty)    FILTER (WHERE t.txn_type = 'RETURN'), 0) AS return_qty,
                    COALESCE(SUM(t.qty)    FILTER (WHERE t.txn_type = 'SCRAP'), 0)  AS scrap_qty,
                    COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'OUT'), 0)    AS out_amount,
                    COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'RETURN'), 0) AS return_amount
                  FROM stock_transaction t
                  WHERE t.txn_type IN ('OUT','RETURN','SCRAP') %s
                  GROUP BY t.item_id
                )
                SELECT %s AS category_name, c.path AS category_sort, i.code, i.name, i.spec, i.unit,
                  a.out_qty, a.return_qty, a.scrap_qty, a.out_qty - a.return_qty AS net_qty,
                  ROUND(a.out_amount, 2) AS out_amount, ROUND(a.return_amount, 2) AS return_amount,
                  ROUND(a.out_amount - a.return_amount, 2) AS net_amount
                FROM agg a
                JOIN material_item i ON i.id = a.item_id
                JOIN material_category c ON c.id = i.category_id
                WHERE a.out_qty <> 0 OR a.return_qty <> 0 OR a.scrap_qty <> 0
                ORDER BY category_name, i.code
                """.formatted(where, CATEGORY_PATH_SQL);
        return named.query(sql, ps, (rs, n) -> new SummaryRow(rs.getString("category_name"), rs.getString("code"),
                rs.getString("name"), rs.getString("spec"), rs.getString("unit"),
                qty(rs, "out_qty"), qty(rs, "return_qty"), qty(rs, "scrap_qty"), qty(rs, "net_qty"),
                rs.getBigDecimal("out_amount"), rs.getBigDecimal("return_amount"), rs.getBigDecimal("net_amount")));
    }

    // ------------------------------------------------------------------ 经费对应表
    public List<FundRow> fundMapping(ReportQuery q) {
        MapSqlParameterSource ps = new MapSqlParameterSource();
        String where = txnFilters(q, ps);
        // 性能: 先按 (项目号, 课程号) 做可并行的哈希聚合(结果只有几十行), 再在小结果上按项目汇总并拼接课程号。
        // 原写法在 64 万行上直接 string_agg(DISTINCT …) 会强制全量排序并落盘(实测 1.0s → 0.18s), 数值口径不变。
        String sql = """
                WITH g AS (
                  SELECT COALESCE(t.project_no, '') AS project_no, t.course_code,
                    COUNT(*) AS txn_count,
                    COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'OUT'), 0)    AS out_amount,
                    COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'RETURN'), 0) AS return_amount
                  FROM stock_transaction t
                  WHERE t.txn_type IN ('OUT','RETURN') %s
                  GROUP BY COALESCE(t.project_no, ''), t.course_code
                ), agg AS (
                  SELECT project_no, SUM(txn_count) AS txn_count, SUM(out_amount) AS out_amount,
                         SUM(return_amount) AS return_amount,
                         string_agg(course_code, ',' ORDER BY course_code) AS course_codes
                  FROM g GROUP BY project_no
                )
                SELECT a.project_no, p.name AS project_name, p.type AS project_type, p.fund_code,
                  u.name AS owner_name, COALESCE(p.course_code, a.course_codes) AS course_code, a.txn_count,
                  ROUND(a.out_amount, 2) AS out_amount, ROUND(a.return_amount, 2) AS return_amount,
                  ROUND(a.out_amount - a.return_amount, 2) AS net_amount, p.budget_amount,
                  CASE WHEN p.budget_amount > 0
                       THEN ROUND((a.out_amount - a.return_amount) / p.budget_amount, 4) END AS budget_used_rate
                FROM agg a
                LEFT JOIN project p ON p.project_no = a.project_no AND p.deleted = 0
                LEFT JOIN sys_user u ON u.id = p.owner_id
                ORDER BY a.project_no = '', a.project_no
                """.formatted(where);
        return named.query(sql, ps, (rs, n) -> {
            String no = rs.getString("project_no");
            return new FundRow(no.isEmpty() ? "(未填写)" : no,
                    rs.getString("project_name") != null ? rs.getString("project_name") : (no.isEmpty() ? "未关联项目" : "未登记项目"),
                    rs.getString("project_type") != null ? rs.getString("project_type") : "OTHER",
                    rs.getString("fund_code"), rs.getString("owner_name"), rs.getString("course_code"),
                    rs.getLong("txn_count"), rs.getBigDecimal("out_amount"), rs.getBigDecimal("return_amount"),
                    rs.getBigDecimal("net_amount"), rs.getBigDecimal("budget_amount"), rs.getBigDecimal("budget_used_rate"));
        });
    }

    // ------------------------------------------------------------------ 明细(流式)
    private static final String DETAIL_SELECT = """
            SELECT t.project_no, p.fund_code, t.create_time, d.doc_no, u.name AS user_name,
                   i.code, i.name, i.spec, i.unit, t.txn_type,
                   CASE WHEN t.txn_type = 'RETURN' THEN -t.qty ELSE t.qty END AS qty, t.unit_price,
                   CASE WHEN t.txn_type = 'RETURN' THEN -t.amount ELSE t.amount END AS amount,
                   t.usage, t.returned_qty
            FROM stock_transaction t
            JOIN stock_document d ON d.id = t.doc_id
            JOIN material_item i ON i.id = t.item_id
            JOIN sys_user u ON u.id = t.user_id
            LEFT JOIN project p ON p.project_no = t.project_no AND p.deleted = 0
            """;

    /** 经费明细: OUT/RETURN 事务, 按项目号、时间排序。 */
    public void streamFundDetails(ReportQuery q, Consumer<TxnLine> consumer) {
        MapSqlParameterSource ps = new MapSqlParameterSource();
        String where = txnFilters(q, ps);
        String sql = DETAIL_SELECT + " WHERE t.txn_type IN ('OUT','RETURN') " + where
                + " ORDER BY t.project_no NULLS LAST, t.create_time, t.id";
        stream(sql, ps, consumer);
    }

    /** 个人领用明细: 该用户 OUT/RETURN 事务, 按时间倒序。 */
    public void streamPersonal(ReportQuery q, Consumer<TxnLine> consumer) {
        MapSqlParameterSource ps = new MapSqlParameterSource();
        String where = txnFilters(q, ps);
        String sql = DETAIL_SELECT + " WHERE t.txn_type IN ('OUT','RETURN') " + where + " ORDER BY t.create_time DESC, t.id DESC";
        stream(sql, ps, consumer);
    }

    private void stream(String sql, MapSqlParameterSource ps, Consumer<TxnLine> consumer) {
        readOnlyTx.executeWithoutResult(s -> streaming.query(sql, ps, rs -> {
            consumer.accept(new TxnLine(rs.getString("project_no"), rs.getString("fund_code"),
                    odt(rs.getTimestamp("create_time")), rs.getString("doc_no"), rs.getString("user_name"),
                    rs.getString("code"), rs.getString("name"), rs.getString("spec"), rs.getString("unit"),
                    rs.getString("txn_type"), qty(rs, "qty"), rs.getBigDecimal("unit_price"),
                    rs.getBigDecimal("amount"), rs.getString("usage"), qty(rs, "returned_qty")));
        }));
    }

    // ------------------------------------------------------------------ 库存台账(流式)
    public void streamInventory(Long categoryId, Consumer<InventoryLine> consumer) {
        MapSqlParameterSource ps = new MapSqlParameterSource();
        int warnDays = sysConfig.getInt(SysConfigService.Keys.EXPIRE_WARN_DAYS, 30);
        ps.addValue("warnDate", LocalDate.now(ZONE).plusDays(warnDays));
        ps.addValue("today", LocalDate.now(ZONE));
        String catWhere = "";
        if (categoryId != null) {
            ps.addValue("catLike", "%/" + categoryId + "/%");
            catWhere = " AND c.path LIKE :catLike";
        }
        String sql = """
                SELECT %s AS category_name, i.code, i.name, i.spec, i.unit,
                       b.batch_code, COALESCE(b.location, i.location) AS location, b.expire_date, b.quantity,
                       COALESCE(b.unit_price, i.unit_price) AS unit_price, ROUND(COALESCE(b.quantity * b.unit_price, 0), 2) AS amount,
                       i.total_stock, COALESCE(i.safe_stock, c.safe_stock) AS safe_stock,
                       (COALESCE(i.safe_stock, c.safe_stock) IS NOT NULL AND i.total_stock < COALESCE(i.safe_stock, c.safe_stock)) AS low,
                       (b.expire_date IS NOT NULL AND b.expire_date < :today) AS expired,
                       (b.expire_date IS NOT NULL AND b.expire_date >= :today AND b.expire_date <= :warnDate) AS expiring
                FROM material_item i
                JOIN material_category c ON c.id = i.category_id
                LEFT JOIN stock_batch b ON b.item_id = i.id AND b.status = 'ACTIVE' AND b.quantity > 0
                WHERE i.deleted = 0 AND i.enabled %s
                ORDER BY category_name, i.code, b.expire_date NULLS LAST, b.id
                """.formatted(CATEGORY_PATH_SQL, catWhere);
        readOnlyTx.executeWithoutResult(s -> streaming.query(sql, ps, rs -> {
            StringBuilder flag = new StringBuilder();
            if (rs.getBoolean("low")) flag.append("低库存");
            if (rs.getBoolean("expired")) flag.append(flag.isEmpty() ? "" : ",").append("已过期");
            else if (rs.getBoolean("expiring")) flag.append(flag.isEmpty() ? "" : ",").append("临期");
            java.sql.Date exp = rs.getDate("expire_date");
            consumer.accept(new InventoryLine(rs.getString("category_name"), rs.getString("code"), rs.getString("name"),
                    rs.getString("spec"), rs.getString("unit"), rs.getString("batch_code"), rs.getString("location"),
                    exp == null ? null : exp.toLocalDate(), qty(rs, "quantity"), rs.getBigDecimal("unit_price"),
                    rs.getBigDecimal("amount"), qty(rs, "total_stock"), qty(rs, "safe_stock"),
                    flag.isEmpty() ? "正常" : flag.toString()));
        }));
    }

    // ------------------------------------------------------------------ 工具
    public String userName(Long userId) {
        List<String> l = jdbc.queryForList("SELECT name FROM sys_user WHERE id = ?", String.class, userId);
        return l.isEmpty() ? String.valueOf(userId) : l.getFirst();
    }

    public String categoryName(Long categoryId) {
        if (categoryId == null) return null;
        List<String> l = jdbc.queryForList("SELECT name FROM material_category WHERE id = ?", String.class, categoryId);
        return l.isEmpty() ? String.valueOf(categoryId) : l.getFirst();
    }

    static BigDecimal qty(ResultSet rs, String col) throws SQLException {
        BigDecimal v = rs.getBigDecimal(col);
        if (v == null) return null;
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }

    static OffsetDateTime odt(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(ZONE).toOffsetDateTime();
    }
}
