package com.caizhitong.module.alert;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 预警查询与人工处理(确认/关闭)。 */
@Service
@RequiredArgsConstructor
public class AlertQueryService {
    static final Set<String> STATUSES = Set.of("OPEN", "ACKED", "RESOLVED");
    static final Set<String> TYPES = Set.of("LOW_STOCK", "EXPIRING", "EXPIRED");

    private final JdbcTemplate jdbc;

    private static final String SELECT = """
            SELECT a.*, i.code AS item_code, i.name AS item_name, i.unit, b.batch_code, u.name AS handled_by_name
            FROM stock_alert a
            JOIN material_item i ON i.id = a.item_id
            LEFT JOIN stock_batch b ON b.id = a.batch_id
            LEFT JOIN sys_user u ON u.id = a.handled_by
            """;

    public PageResult<AlertVO> page(String status, String alertType, long page, long size) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (StringUtils.hasText(status)) {
            List<String> ss = List.of(status.toUpperCase().split(","));
            if (!STATUSES.containsAll(ss)) throw BizException.badRequest("status 取值错误");
            where.append(" AND a.status = ANY(?::varchar[])");
            args.add("{" + String.join(",", ss) + "}");
        }
        if (StringUtils.hasText(alertType)) {
            String t = alertType.toUpperCase();
            if (!TYPES.contains(t)) throw BizException.badRequest("alertType 取值错误");
            where.append(" AND a.alert_type = ?");
            args.add(t);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM stock_alert a" + where, Long.class, args.toArray());
        long p = Math.max(1, page), s = Math.min(500, Math.max(1, size));
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(s);
        pageArgs.add((p - 1) * s);
        List<AlertVO> rows = jdbc.query(SELECT + where
                        + " ORDER BY CASE a.status WHEN 'OPEN' THEN 0 WHEN 'ACKED' THEN 1 ELSE 2 END, a.created_at DESC, a.id DESC LIMIT ? OFFSET ?",
                (rs, n) -> map(rs), pageArgs.toArray());
        return PageResult.of(rows, total == null ? 0 : total, p, s);
    }

    public AlertVO get(Long id) {
        List<AlertVO> l = jdbc.query(SELECT + " WHERE a.id = ?", (rs, n) -> map(rs), id);
        if (l.isEmpty()) throw BizException.notFound("预警");
        return l.getFirst();
    }

    @Transactional
    public AlertVO ack(Long id, Long userId) {
        int n = jdbc.update("UPDATE stock_alert SET status = 'ACKED', handled_by = ? WHERE id = ? AND status = 'OPEN'", userId, id);
        if (n == 0) {
            get(id);
            throw new BizException(ErrorCode.CONFLICT, "仅未处理(OPEN)的预警可确认");
        }
        return get(id);
    }

    @Transactional
    public AlertVO resolve(Long id, Long userId) {
        int n = jdbc.update("UPDATE stock_alert SET status = 'RESOLVED', handled_by = ?, resolved_at = now() WHERE id = ? AND status <> 'RESOLVED'",
                userId, id);
        if (n == 0) {
            get(id);
            throw new BizException(ErrorCode.CONFLICT, "预警已关闭");
        }
        return get(id);
    }

    static AlertVO map(ResultSet rs) throws SQLException {
        return new AlertVO(rs.getLong("id"), rs.getLong("item_id"), rs.getString("item_code"), rs.getString("item_name"),
                rs.getString("unit"), rs.getObject("batch_id", Long.class), rs.getString("batch_code"),
                rs.getString("alert_type"), strip(rs.getBigDecimal("current_qty")), strip(rs.getBigDecimal("threshold")),
                rs.getString("status"), rs.getString("message"), odt(rs.getTimestamp("notified_at")),
                rs.getString("notify_channels"), rs.getString("handled_by_name"), odt(rs.getTimestamp("created_at")),
                odt(rs.getTimestamp("resolved_at")));
    }

    static BigDecimal strip(BigDecimal v) {
        if (v == null) return null;
        BigDecimal s = v.stripTrailingZeros();
        return s.scale() < 0 ? s.setScale(0) : s;
    }

    static java.time.OffsetDateTime odt(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(AlertService.ZONE).toOffsetDateTime();
    }
}
