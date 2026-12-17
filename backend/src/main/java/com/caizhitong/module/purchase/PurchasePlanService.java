package com.caizhitong.module.purchase;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.module.alert.AlertService;
import com.caizhitong.module.purchase.PurchaseDtos.FromAlertsReq;
import com.caizhitong.module.purchase.PurchaseDtos.LineReq;
import com.caizhitong.module.purchase.PurchaseDtos.LineVO;
import com.caizhitong.module.purchase.PurchaseDtos.PlanDetailVO;
import com.caizhitong.module.purchase.PurchaseDtos.PlanReq;
import com.caizhitong.module.purchase.PurchaseDtos.PlanVO;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 采购计划。状态机:
 * <pre>
 *   DRAFT → SUBMITTED → APPROVED(需 TEACHER/ADMIN) → ORDERED → RECEIVED
 *   DRAFT / SUBMITTED / APPROVED / ORDERED → CANCELLED;  SUBMITTED → DRAFT(退回修改)
 * </pre>
 * 到货(RECEIVED)时把明细关联的预警标记 RESOLVED; 若库存已恢复 AlertService.evaluate 也会自动关闭。
 */
@Service
@RequiredArgsConstructor
public class PurchasePlanService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "DRAFT", Set.of("SUBMITTED", "CANCELLED"),
            "SUBMITTED", Set.of("APPROVED", "DRAFT", "CANCELLED"),
            "APPROVED", Set.of("ORDERED", "CANCELLED"),
            "ORDERED", Set.of("RECEIVED", "CANCELLED"),
            "RECEIVED", Set.of(),
            "CANCELLED", Set.of());

    private final JdbcTemplate jdbc;
    private final DocNoGenerator docNo;
    private final AlertService alertService;

    private static final String PLAN_SELECT = """
            SELECT p.*, cu.name AS creator_name, au.name AS approver_name, s.name AS supplier_name
            FROM purchase_plan p
            JOIN sys_user cu ON cu.id = p.creator_id
            LEFT JOIN sys_user au ON au.id = p.approver_id
            LEFT JOIN supplier s ON s.id = p.supplier_id
            """;

    public PageResult<PlanVO> page(String status, long page, long size) {
        long p = Math.max(1, page), s = Math.min(500, Math.max(1, size));
        String where = StringUtils.hasText(status) ? " WHERE p.status = ?" : "";
        Object[] args = StringUtils.hasText(status) ? new Object[]{status.toUpperCase()} : new Object[0];
        Long total = jdbc.queryForObject("SELECT count(*) FROM purchase_plan p" + where, Long.class, args);
        List<Object> pa = new ArrayList<>(List.of(args));
        pa.add(s);
        pa.add((p - 1) * s);
        List<PlanVO> rows = jdbc.query(PLAN_SELECT + where + " ORDER BY p.created_at DESC, p.id DESC LIMIT ? OFFSET ?",
                (rs, n) -> mapPlan(rs), pa.toArray());
        return PageResult.of(rows, total == null ? 0 : total, p, s);
    }

    public PlanDetailVO detail(Long id) {
        List<PlanVO> l = jdbc.query(PLAN_SELECT + " WHERE p.id = ?", (rs, n) -> mapPlan(rs), id);
        if (l.isEmpty()) throw BizException.notFound("采购计划");
        return PlanDetailVO.of(l.getFirst(), lines(id));
    }

    public List<LineVO> lines(Long planId) {
        return jdbc.query("""
                SELECT l.*, i.code, i.name, i.spec, i.unit, i.total_stock, COALESCE(i.safe_stock, c.safe_stock) AS safe_stock
                FROM purchase_plan_item l
                JOIN material_item i ON i.id = l.item_id
                JOIN material_category c ON c.id = i.category_id
                WHERE l.plan_id = ? ORDER BY l.id
                """, (rs, n) -> new LineVO(rs.getLong("id"), rs.getLong("item_id"), rs.getString("code"), rs.getString("name"),
                rs.getString("spec"), rs.getString("unit"), strip(rs.getBigDecimal("total_stock")),
                strip(rs.getBigDecimal("safe_stock")), rs.getObject("alert_id", Long.class), strip(rs.getBigDecimal("qty")),
                rs.getBigDecimal("est_price"), rs.getBigDecimal("amount"), rs.getString("remark")), planId);
    }

    /**
     * 从预警生成采购草稿: 只取 LOW_STOCK(临期/过期预警按材料合并, 也按低库存公式计算);
     * 建议量 = max(安全库存 × 2 − 当前库存, 1), 预估单价 = 材料单价; 同一材料多条预警合并为一行。
     */
    @Transactional
    public PlanDetailVO fromAlerts(FromAlertsReq req, LoginUser user) {
        String arr = req.alertIds().stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT DISTINCT ON (a.item_id) a.id AS alert_id, a.item_id, i.total_stock, i.unit_price, i.supplier_id,
                       COALESCE(i.safe_stock, c.safe_stock) AS safe_stock, i.name
                FROM stock_alert a
                JOIN material_item i ON i.id = a.item_id AND i.deleted = 0
                JOIN material_category c ON c.id = i.category_id
                WHERE a.id = ANY(?::bigint[]) AND a.status <> 'RESOLVED'
                ORDER BY a.item_id, CASE a.alert_type WHEN 'LOW_STOCK' THEN 0 ELSE 1 END, a.id
                """, arr);
        if (rows.isEmpty()) throw BizException.badRequest("所选预警不存在或已关闭");
        List<LineReq> lines = new ArrayList<>();
        Set<Long> suppliers = new java.util.HashSet<>();
        for (Map<String, Object> r : rows) {
            BigDecimal safe = (BigDecimal) r.get("safe_stock");
            BigDecimal cur = (BigDecimal) r.get("total_stock");
            lines.add(new LineReq(((Number) r.get("item_id")).longValue(), suggestQty(safe, cur),
                    (BigDecimal) r.get("unit_price"), null, ((Number) r.get("alert_id")).longValue()));
            suppliers.add(r.get("supplier_id") == null ? null : ((Number) r.get("supplier_id")).longValue());
        }
        Long supplier = suppliers.size() == 1 ? suppliers.iterator().next() : null;
        String title = StringUtils.hasText(req.title()) ? req.title() : "预警补货采购计划";
        return create(new PlanReq(title, supplier, "由 " + rows.size() + " 条库存预警生成", lines), user);
    }

    /** 建议采购量 = max(安全库存 × 2 − 当前库存, 1)。无安全库存时取 1。 */
    public static BigDecimal suggestQty(BigDecimal safeStock, BigDecimal current) {
        if (safeStock == null) return BigDecimal.ONE;
        BigDecimal q = safeStock.multiply(BigDecimal.TWO).subtract(current == null ? BigDecimal.ZERO : current);
        q = q.setScale(3, RoundingMode.UP);
        return q.compareTo(BigDecimal.ONE) < 0 ? BigDecimal.ONE : strip(q);
    }

    @Transactional
    public PlanDetailVO create(PlanReq req, LoginUser user) {
        Long id = jdbc.queryForObject("""
                INSERT INTO purchase_plan (plan_no, title, status, creator_id, supplier_id, remark)
                VALUES (?, ?, 'DRAFT', ?, ?, ?) RETURNING id
                """, Long.class, docNo.next("PP"), req.title(), user.id(), req.supplierId(), req.remark());
        writeLines(id, req.lines());
        return detail(id);
    }

    @Transactional
    public PlanDetailVO update(Long id, PlanReq req) {
        String st = lockStatus(id);
        if (!"DRAFT".equals(st)) throw new BizException(ErrorCode.DOC_STATUS_INVALID, "仅草稿状态可修改");
        jdbc.update("UPDATE purchase_plan SET title = ?, supplier_id = ?, remark = ?, updated_at = now() WHERE id = ?",
                req.title(), req.supplierId(), req.remark(), id);
        jdbc.update("DELETE FROM purchase_plan_item WHERE plan_id = ?", id);
        writeLines(id, req.lines());
        return detail(id);
    }

    private void writeLines(Long planId, List<LineReq> lines) {
        Set<Long> itemIds = lines.stream().map(LineReq::itemId).collect(Collectors.toSet());
        Integer found = jdbc.queryForObject("SELECT count(*) FROM material_item WHERE deleted = 0 AND id = ANY(?::bigint[])",
                Integer.class, itemIds.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")));
        if (found == null || found != itemIds.size()) throw BizException.badRequest("明细中存在无效材料");
        jdbc.batchUpdate("""
                INSERT INTO purchase_plan_item (plan_id, item_id, alert_id, qty, est_price, amount, remark)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, lines, 500, (ps, l) -> {
            ps.setLong(1, planId);
            ps.setLong(2, l.itemId());
            ps.setObject(3, l.alertId());
            ps.setBigDecimal(4, l.qty());
            ps.setBigDecimal(5, l.estPrice().setScale(2, RoundingMode.HALF_UP));
            ps.setBigDecimal(6, l.qty().multiply(l.estPrice()).setScale(2, RoundingMode.HALF_UP));
            ps.setString(7, l.remark());
        });
        jdbc.update("""
                UPDATE purchase_plan SET total_amount = (SELECT COALESCE(SUM(amount), 0) FROM purchase_plan_item WHERE plan_id = ?)
                WHERE id = ?
                """, planId, planId);
    }

    @Transactional
    public PlanDetailVO changeStatus(Long id, String target, LoginUser user) {
        String to = target == null ? "" : target.trim().toUpperCase();
        if (!TRANSITIONS.containsKey(to)) throw BizException.badRequest("未知状态: " + target);
        String from = lockStatus(id);
        if (!TRANSITIONS.get(from).contains(to)) {
            throw new BizException(ErrorCode.DOC_STATUS_INVALID, "不允许从 " + from + " 变更为 " + to);
        }
        if ("APPROVED".equals(to) && !(user.isAdmin() || user.hasRole(Role.TEACHER))) {
            throw new BizException(ErrorCode.FORBIDDEN, "采购计划需教师/PI 审批");
        }
        if (!"APPROVED".equals(to) && !"CANCELLED".equals(to) && !(user.isAdmin() || user.hasRole(Role.PURCHASER))) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅采购员可执行该操作");
        }
        if ("SUBMITTED".equals(to)) {
            Integer n = jdbc.queryForObject("SELECT count(*) FROM purchase_plan_item WHERE plan_id = ?", Integer.class, id);
            if (n == null || n == 0) throw BizException.badRequest("采购计划没有明细");
        }
        if ("APPROVED".equals(to)) {
            jdbc.update("UPDATE purchase_plan SET status = ?, approver_id = ?, updated_at = now() WHERE id = ?", to, user.id(), id);
        } else {
            jdbc.update("UPDATE purchase_plan SET status = ?, updated_at = now() WHERE id = ?", to, id);
        }
        if ("RECEIVED".equals(to)) {
            List<Long> alertIds = jdbc.queryForList("SELECT alert_id FROM purchase_plan_item WHERE plan_id = ? AND alert_id IS NOT NULL",
                    Long.class, id);
            alertService.resolveByIds(alertIds, user.id());
            // 到货入库若已完成, 重新评估以保证状态一致(仍不足的会重新产生预警)
            List<Long> itemIds = jdbc.queryForList("SELECT DISTINCT item_id FROM purchase_plan_item WHERE plan_id = ?", Long.class, id);
            alertService.evaluate(itemIds);
        }
        return detail(id);
    }

    @Transactional
    public PlanDetailVO attachContract(Long id, Long fileId) {
        lockStatus(id);
        Integer f = jdbc.queryForObject("SELECT count(*) FROM sys_file WHERE id = ?", Integer.class, fileId);
        if (f == null || f == 0) throw BizException.notFound("合同文件");
        jdbc.update("UPDATE purchase_plan SET contract_file_id = ?, updated_at = now() WHERE id = ?", fileId, id);
        jdbc.update("UPDATE sys_file SET biz_type = 'CONTRACT', biz_id = ? WHERE id = ? AND biz_id IS NULL", id, fileId);
        return detail(id);
    }

    private String lockStatus(Long id) {
        List<String> l = jdbc.queryForList("SELECT status FROM purchase_plan WHERE id = ? FOR UPDATE", String.class, id);
        if (l.isEmpty()) throw BizException.notFound("采购计划");
        return l.getFirst();
    }

    static PlanVO mapPlan(ResultSet rs) throws SQLException {
        return new PlanVO(rs.getLong("id"), rs.getString("plan_no"), rs.getString("title"), rs.getString("status"),
                rs.getLong("creator_id"), rs.getString("creator_name"), rs.getObject("approver_id", Long.class),
                rs.getString("approver_name"), rs.getObject("supplier_id", Long.class), rs.getString("supplier_name"),
                rs.getBigDecimal("total_amount"), rs.getObject("contract_file_id", Long.class), rs.getString("remark"),
                odt(rs.getTimestamp("created_at")), odt(rs.getTimestamp("updated_at")));
    }

    static BigDecimal strip(BigDecimal v) {
        if (v == null) return null;
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }

    static java.time.OffsetDateTime odt(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(ZONE).toOffsetDateTime();
    }
}
