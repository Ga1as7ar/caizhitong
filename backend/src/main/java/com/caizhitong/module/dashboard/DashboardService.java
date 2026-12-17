package com.caizhitong.module.dashboard;

import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.dashboard.DashboardVOs.CategoryShare;
import com.caizhitong.module.dashboard.DashboardVOs.MyDashboard;
import com.caizhitong.module.dashboard.DashboardVOs.OverviewVO;
import com.caizhitong.module.dashboard.DashboardVOs.RecentTxn;
import com.caizhitong.module.dashboard.DashboardVOs.TopItem;
import com.caizhitong.module.dashboard.DashboardVOs.TrendPoint;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 仪表盘统计。overview 为全库统计, 结果用 Caffeine 缓存 30 秒(高频首页请求只打一次数据库);
 * trend/top/category-share 以天数为 key 缓存 30 秒; my 为个人数据不缓存。
 */
@Service
public class DashboardService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbc;
    private final SysConfigService sysConfig;
    private final Cache<String, Object> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(30)).maximumSize(200).build();

    public DashboardService(JdbcTemplate jdbc, SysConfigService sysConfig) {
        this.jdbc = jdbc;
        this.sysConfig = sysConfig;
    }

    /** 清除缓存(测试或数据批量变更后使用)。 */
    public void evictAll() {
        cache.invalidateAll();
    }

    public OverviewVO overview() {
        return (OverviewVO) cache.get("overview", k -> loadOverview());
    }

    OverviewVO loadOverview() {
        LocalDate today = LocalDate.now(ZONE);
        OffsetDateTime dayStart = today.atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime monthStart = today.withDayOfMonth(1).atStartOfDay(ZONE).toOffsetDateTime();
        LocalDate warnDate = today.plusDays(sysConfig.getInt(SysConfigService.Keys.EXPIRE_WARN_DAYS, 30));
        // 一次 SQL 多个标量子查询, 各自走索引
        return jdbc.queryForObject("""
                SELECT
                  (SELECT count(*) FROM material_item WHERE deleted = 0 AND enabled) AS item_count,
                  (SELECT count(*) FROM stock_batch WHERE status = 'ACTIVE' AND quantity > 0) AS batch_count,
                  (SELECT COALESCE(ROUND(SUM(b.quantity * b.unit_price), 2), 0) FROM stock_batch b
                     JOIN material_item i ON i.id = b.item_id AND i.deleted = 0
                    WHERE b.status = 'ACTIVE') AS total_stock_amount,
                  (SELECT count(*) FROM material_item i JOIN material_category c ON c.id = i.category_id
                    WHERE i.deleted = 0 AND i.enabled AND COALESCE(i.safe_stock, c.safe_stock) IS NOT NULL
                      AND i.total_stock < COALESCE(i.safe_stock, c.safe_stock)) AS low_stock_count,
                  (SELECT count(*) FROM stock_batch WHERE status = 'ACTIVE' AND quantity > 0
                      AND expire_date IS NOT NULL AND expire_date <= ?) AS expiring_count,
                  (SELECT count(*) FROM stock_alert WHERE status <> 'RESOLVED') AS open_alert_count,
                  (SELECT count(*) FROM stock_document WHERE doc_type = 'OUT' AND status = 'COMPLETED' AND created_at >= ?) AS today_out,
                  (SELECT count(*) FROM stock_document WHERE doc_type = 'IN' AND status = 'COMPLETED' AND created_at >= ?) AS today_in,
                  (SELECT COALESCE(SUM(amount) FILTER (WHERE txn_type = 'OUT'), 0)
                        - COALESCE(SUM(amount) FILTER (WHERE txn_type = 'RETURN'), 0)
                     FROM stock_transaction WHERE txn_type IN ('OUT','RETURN') AND create_time >= ?) AS month_out_amount,
                  (SELECT count(*) FROM stock_document WHERE status = 'PENDING_APPROVAL') AS pending_count
                """, (rs, n) -> new OverviewVO(rs.getLong("item_count"), rs.getLong("batch_count"),
                money(rs, "total_stock_amount"), rs.getLong("low_stock_count"), rs.getLong("expiring_count"),
                rs.getLong("open_alert_count"), rs.getLong("today_out"), rs.getLong("today_in"),
                money(rs, "month_out_amount"), rs.getLong("pending_count")),
                warnDate, dayStart, dayStart, monthStart);
    }

    @SuppressWarnings("unchecked")
    public List<TrendPoint> trend(int days) {
        int d = clamp(days, 1, 366);
        return (List<TrendPoint>) cache.get("trend:" + d, k -> loadTrend(d));
    }

    List<TrendPoint> loadTrend(int days) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate start = today.minusDays(days - 1L);
        // generate_series 生成完整日期序列, LEFT JOIN 补齐无数据的日期(值为 0); 出库为净出库(RETURN 冲减)
        return jdbc.query("""
                WITH days AS (
                  SELECT generate_series(?::date, ?::date, interval '1 day')::date AS d
                ), agg AS (
                  SELECT (create_time AT TIME ZONE 'Asia/Shanghai')::date AS d,
                    COALESCE(SUM(qty) FILTER (WHERE txn_type = 'IN'), 0) AS in_qty,
                    COALESCE(SUM(qty) FILTER (WHERE txn_type = 'OUT'), 0) - COALESCE(SUM(qty) FILTER (WHERE txn_type = 'RETURN'), 0) AS out_qty,
                    COALESCE(SUM(amount) FILTER (WHERE txn_type = 'IN'), 0) AS in_amount,
                    COALESCE(SUM(amount) FILTER (WHERE txn_type = 'OUT'), 0) - COALESCE(SUM(amount) FILTER (WHERE txn_type = 'RETURN'), 0) AS out_amount
                  FROM stock_transaction
                  WHERE txn_type IN ('IN','OUT','RETURN') AND create_time >= ? AND create_time < ?
                  GROUP BY 1
                )
                SELECT days.d, COALESCE(a.in_qty, 0) AS in_qty, COALESCE(a.out_qty, 0) AS out_qty,
                       COALESCE(a.in_amount, 0) AS in_amount, COALESCE(a.out_amount, 0) AS out_amount
                FROM days LEFT JOIN agg a ON a.d = days.d ORDER BY days.d
                """, (rs, n) -> new TrendPoint(rs.getDate("d").toLocalDate(), qty(rs, "in_qty"), qty(rs, "out_qty"),
                money(rs, "in_amount"), money(rs, "out_amount")),
                start, today, start.atStartOfDay(ZONE).toOffsetDateTime(), today.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
    }

    @SuppressWarnings("unchecked")
    public List<TopItem> topItems(int days, int limit) {
        int d = clamp(days, 1, 366);
        int l = clamp(limit, 1, 50);
        return (List<TopItem>) cache.get("top:" + d + ":" + l, k -> jdbc.query("""
                SELECT t.item_id, i.name, i.unit,
                  COALESCE(SUM(t.qty) FILTER (WHERE t.txn_type = 'OUT'), 0) - COALESCE(SUM(t.qty) FILTER (WHERE t.txn_type = 'RETURN'), 0) AS qty,
                  COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'OUT'), 0) - COALESCE(SUM(t.amount) FILTER (WHERE t.txn_type = 'RETURN'), 0) AS amount
                FROM stock_transaction t JOIN material_item i ON i.id = t.item_id
                WHERE t.txn_type IN ('OUT','RETURN') AND t.create_time >= ?
                GROUP BY t.item_id, i.name, i.unit
                HAVING COALESCE(SUM(t.qty) FILTER (WHERE t.txn_type = 'OUT'), 0) > 0
                ORDER BY amount DESC, qty DESC, t.item_id
                LIMIT ?
                """, (rs, n) -> new TopItem(rs.getLong("item_id"), rs.getString("name"), rs.getString("unit"),
                qty(rs, "qty"), money(rs, "amount")),
                LocalDate.now(ZONE).minusDays(d - 1L).atStartOfDay(ZONE).toOffsetDateTime(), l));
    }

    @SuppressWarnings("unchecked")
    public List<CategoryShare> categoryShare() {
        // 一级类目 ID = path 第一段(/1/5/ → 1); 库存金额按 ACTIVE 批次 数量×单价
        return (List<CategoryShare>) cache.get("category-share", k -> jdbc.query("""
                WITH item_root AS (
                  SELECT i.id AS item_id, split_part(c.path, '/', 2)::bigint AS root_id
                  FROM material_item i JOIN material_category c ON c.id = i.category_id
                  WHERE i.deleted = 0 AND c.path ~ '^/[0-9]+/'
                ), amt AS (
                  SELECT ir.root_id, COUNT(DISTINCT ir.item_id) AS item_count,
                         COALESCE(SUM(b.quantity * b.unit_price), 0) AS stock_amount
                  FROM item_root ir
                  LEFT JOIN stock_batch b ON b.item_id = ir.item_id AND b.status = 'ACTIVE'
                  GROUP BY ir.root_id
                )
                SELECT r.id, r.name, ROUND(a.stock_amount, 2) AS stock_amount, a.item_count
                FROM amt a JOIN material_category r ON r.id = a.root_id AND r.deleted = 0
                ORDER BY stock_amount DESC, r.sort, r.id
                """, (rs, n) -> new CategoryShare(rs.getLong("id"), rs.getString("name"), money(rs, "stock_amount"),
                rs.getLong("item_count"))));
    }

    public MyDashboard my(Long userId) {
        LocalDate today = LocalDate.now(ZONE);
        OffsetDateTime monthStart = today.withDayOfMonth(1).atStartOfDay(ZONE).toOffsetDateTime();
        BigDecimal used = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount) FILTER (WHERE txn_type = 'OUT'), 0) - COALESCE(SUM(amount) FILTER (WHERE txn_type = 'RETURN'), 0)
                FROM stock_transaction WHERE user_id = ? AND txn_type IN ('OUT','RETURN') AND create_time >= ?
                """, BigDecimal.class, userId, monthStart);
        BigDecimal quota = jdbc.query("SELECT monthly_quota FROM sys_user WHERE id = ?",
                rs -> rs.next() ? rs.getBigDecimal(1) : null, userId);
        if (quota == null) {
            quota = sysConfig.getDecimal(SysConfigService.Keys.MONTHLY_QUOTA_DEFAULT, new BigDecimal("2000"));
        }
        Long pending = jdbc.queryForObject("""
                SELECT count(*) FROM stock_transaction WHERE user_id = ? AND txn_type = 'OUT' AND qty > returned_qty
                """, Long.class, userId);
        List<RecentTxn> recent = jdbc.query("""
                SELECT t.*, d.doc_no, b.batch_code, i.code AS item_code, i.name AS item_name, i.unit, u.name AS user_name
                FROM stock_transaction t
                JOIN stock_document d ON d.id = t.doc_id
                JOIN stock_batch b ON b.id = t.batch_id
                JOIN material_item i ON i.id = t.item_id
                JOIN sys_user u ON u.id = t.user_id
                WHERE t.user_id = ? ORDER BY t.create_time DESC, t.id DESC LIMIT 5
                """, (rs, n) -> {
            String type = rs.getString("txn_type");
            BigDecimal q = qty(rs, "qty");
            BigDecimal ret = qty(rs, "returned_qty");
            return new RecentTxn(rs.getLong("id"), rs.getLong("doc_id"), rs.getString("doc_no"), rs.getLong("batch_id"),
                    rs.getString("batch_code"), rs.getLong("item_id"), rs.getString("item_code"), rs.getString("item_name"),
                    rs.getString("unit"), rs.getLong("category_id"), type, q, rs.getBigDecimal("unit_price"),
                    rs.getBigDecimal("amount"), qty(rs, "balance_after"), rs.getLong("user_id"), rs.getString("user_name"),
                    rs.getString("project_no"), rs.getString("course_code"), rs.getString("semester_code"),
                    rs.getString("usage"), (Long) rs.getObject("ref_txn_id", Long.class), ret,
                    "OUT".equals(type) ? q.subtract(ret) : null, rs.getString("remark"), odt(rs.getTimestamp("create_time")));
        }, userId);
        return new MyDashboard(used.setScale(2, java.math.RoundingMode.HALF_UP), quota, pending == null ? 0 : pending, recent);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    static BigDecimal money(ResultSet rs, String col) throws SQLException {
        BigDecimal v = rs.getBigDecimal(col);
        return v == null ? BigDecimal.ZERO.setScale(2) : v.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    static BigDecimal qty(ResultSet rs, String col) throws SQLException {
        BigDecimal v = rs.getBigDecimal(col);
        if (v == null) return BigDecimal.ZERO;
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }

    static OffsetDateTime odt(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(ZONE).toOffsetDateTime();
    }
}
