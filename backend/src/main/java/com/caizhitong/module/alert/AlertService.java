package com.caizhitong.module.alert;

import com.caizhitong.common.sysconfig.SysConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 库存预警评估(低库存 / 临期 / 过期), 全部为集合式 SQL, 不逐条循环。
 * <ul>
 *   <li>生效安全库存 = 材料 safe_stock ?? 类目 safe_stock; total_stock 低于它时插入 OPEN 预警;</li>
 *   <li>插入使用 {@code INSERT ... ON CONFLICT DO NOTHING}, 依赖唯一索引 uk_alert_open
 *       (同一材料/类型/批次仅一条未关闭预警), 并发评估也不会重复;</li>
 *   <li>补足库存(或批次耗尽/报废/有效期修正)后自动 RESOLVED;</li>
 *   <li>临期: ACTIVE 且有余量的批次 expire_date ∈ [今天, 今天+N]; 过期: expire_date < 今天(过期时同批次临期预警自动关闭)。</li>
 * </ul>
 * 评估只负责落库, 返回新产生的预警 ID; 通知由 {@link AlertNotifier} 异步发送。
 */
@Slf4j
@Service
public class AlertService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbc;
    private final SysConfigService sysConfig;

    public AlertService(JdbcTemplate jdbc, SysConfigService sysConfig) {
        this.jdbc = jdbc;
        this.sysConfig = sysConfig;
    }

    public record EvaluateResult(List<Long> created, int resolved) {
    }

    /** 评估指定材料; itemIds 为 null 表示全量扫描。 */
    @Transactional
    public EvaluateResult evaluate(Collection<Long> itemIds) {
        if (itemIds != null && itemIds.isEmpty()) return new EvaluateResult(List.of(), 0);
        String arr = itemIds == null ? null : itemIds.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        LocalDate today = LocalDate.now(ZONE);
        LocalDate warnDate = today.plusDays(Math.max(0, sysConfig.getInt(SysConfigService.Keys.EXPIRE_WARN_DAYS, 30)));
        List<Long> created = new ArrayList<>();
        int resolved = 0;

        // ---------------- 低库存
        String itemFilter = arr == null ? "" : " AND i.id = ANY(?::bigint[])";
        Object[] p1 = arr == null ? new Object[0] : new Object[]{arr};
        created.addAll(jdbc.queryForList("""
                INSERT INTO stock_alert (item_id, alert_type, current_qty, threshold, status, message)
                SELECT i.id, 'LOW_STOCK', i.total_stock, COALESCE(i.safe_stock, c.safe_stock), 'OPEN',
                       i.name || '(' || i.code || ') 当前库存 ' || trim_scale(i.total_stock) || i.unit
                         || ', 低于安全库存 ' || trim_scale(COALESCE(i.safe_stock, c.safe_stock)) || i.unit
                FROM material_item i JOIN material_category c ON c.id = i.category_id
                WHERE i.deleted = 0 AND i.enabled AND COALESCE(i.safe_stock, c.safe_stock) IS NOT NULL
                  AND i.total_stock < COALESCE(i.safe_stock, c.safe_stock) %s
                ON CONFLICT DO NOTHING
                RETURNING id
                """.formatted(itemFilter), Long.class, p1));
        // 已存在的未关闭预警: 刷新当前数量
        jdbc.update("""
                UPDATE stock_alert a SET current_qty = i.total_stock, threshold = COALESCE(i.safe_stock, c.safe_stock)
                FROM material_item i JOIN material_category c ON c.id = i.category_id
                WHERE a.item_id = i.id AND a.alert_type = 'LOW_STOCK' AND a.status <> 'RESOLVED'
                  AND (a.current_qty IS DISTINCT FROM i.total_stock) %s
                """.formatted(itemFilter), p1);
        resolved += jdbc.update("""
                UPDATE stock_alert a SET status = 'RESOLVED', resolved_at = now(), current_qty = i.total_stock
                FROM material_item i JOIN material_category c ON c.id = i.category_id
                WHERE a.item_id = i.id AND a.alert_type = 'LOW_STOCK' AND a.status <> 'RESOLVED'
                  AND (i.deleted <> 0 OR NOT i.enabled OR COALESCE(i.safe_stock, c.safe_stock) IS NULL
                       OR i.total_stock >= COALESCE(i.safe_stock, c.safe_stock)) %s
                """.formatted(itemFilter), p1);

        // ---------------- 临期 / 过期(批次级)
        String batchFilter = arr == null ? "" : " AND b.item_id = ANY(?::bigint[])";
        Object[] p2 = arr == null ? new Object[]{today, today, warnDate} : new Object[]{today, today, warnDate, arr};
        created.addAll(jdbc.queryForList("""
                INSERT INTO stock_alert (item_id, batch_id, alert_type, current_qty, threshold, status, message)
                SELECT b.item_id, b.id, x.t, b.quantity, NULL, 'OPEN',
                       i.name || ' 批次 ' || b.batch_code || CASE x.t WHEN 'EXPIRED' THEN ' 已于 ' ELSE ' 将于 ' END
                         || to_char(b.expire_date, 'YYYY-MM-DD') || CASE x.t WHEN 'EXPIRED' THEN ' 过期' ELSE ' 到期' END
                         || ', 剩余 ' || trim_scale(b.quantity) || i.unit
                FROM stock_batch b
                JOIN material_item i ON i.id = b.item_id AND i.deleted = 0
                CROSS JOIN LATERAL (SELECT CASE WHEN b.expire_date < ?::date THEN 'EXPIRED' ELSE 'EXPIRING' END AS t) x
                WHERE b.status = 'ACTIVE' AND b.quantity > 0 AND b.expire_date IS NOT NULL
                  AND (b.expire_date < ?::date OR b.expire_date <= ?::date) %s
                ON CONFLICT DO NOTHING
                RETURNING id
                """.formatted(batchFilter), Long.class, p2));
        Object[] p3 = arr == null ? new Object[]{today, today, warnDate} : new Object[]{today, today, warnDate, arr};
        resolved += jdbc.update("""
                UPDATE stock_alert a SET status = 'RESOLVED', resolved_at = now(), current_qty = b.quantity
                FROM stock_batch b
                WHERE a.batch_id = b.id AND a.alert_type IN ('EXPIRING','EXPIRED') AND a.status <> 'RESOLVED'
                  AND (b.status <> 'ACTIVE' OR b.quantity <= 0 OR b.expire_date IS NULL
                       OR (a.alert_type = 'EXPIRED' AND b.expire_date >= ?::date)
                       OR (a.alert_type = 'EXPIRING' AND (b.expire_date < ?::date OR b.expire_date > ?::date))) %s
                """.formatted(batchFilter), p3);
        if (!created.isEmpty() || resolved > 0) {
            log.info("预警评估: 新增 {} 条, 自动关闭 {} 条 (范围: {})", created.size(), resolved,
                    itemIds == null ? "全量" : itemIds.size() + " 个材料");
        }
        return new EvaluateResult(created, resolved);
    }

    /** 采购到货: 把采购计划关联的预警标记 RESOLVED(库存已恢复时 evaluate 也会自动关闭)。 */
    @Transactional
    public int resolveByIds(Collection<Long> alertIds, Long handledBy) {
        if (alertIds == null || alertIds.isEmpty()) return 0;
        return jdbc.update("""
                UPDATE stock_alert SET status = 'RESOLVED', resolved_at = now(), handled_by = COALESCE(?, handled_by)
                WHERE id = ANY(?::bigint[]) AND status <> 'RESOLVED'
                """, handledBy, alertIds.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")));
    }
}
