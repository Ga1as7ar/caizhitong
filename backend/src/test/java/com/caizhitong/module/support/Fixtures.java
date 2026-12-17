package com.caizhitong.module.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 测试数据构造器: 直接用 JdbcTemplate 写入类目/材料/批次/单据/事务(库存业务接口在其他模块)。
 * 每个实例使用唯一前缀隔离, 避免不同测试之间互相干扰。
 */
public class Fixtures {
    private static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000);

    private final JdbcTemplate jdbc;
    public final String p;

    public Fixtures(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.p = "T" + Long.toString(SEQ.incrementAndGet(), 36).toUpperCase();
    }

    public String uniq(String s) {
        return p + s + Long.toString(SEQ.incrementAndGet(), 36).toUpperCase();
    }

    public Long user(String role, String name) {
        return jdbc.queryForObject("""
                INSERT INTO sys_user (username, name, role, email, enabled) VALUES (?, ?, ?, ?, TRUE) RETURNING id
                """, Long.class, uniq("u").toLowerCase(), name, role, uniq("m").toLowerCase() + "@t.local");
    }

    public Long category(Long parentId, String name, BigDecimal safeStock) {
        Long id = jdbc.queryForObject("""
                INSERT INTO material_category (parent_id, name, level, path, safe_stock) VALUES (?, ?, ?, '/', ?) RETURNING id
                """, Long.class, parentId == null ? 0L : parentId, p + name, parentId == null ? 1 : 2, safeStock);
        String parentPath = parentId == null ? "/" : jdbc.queryForObject("SELECT path FROM material_category WHERE id = ?", String.class, parentId);
        jdbc.update("UPDATE material_category SET path = ? WHERE id = ?", parentPath + id + "/", id);
        return id;
    }

    public Long item(Long categoryId, String name, String spec, String price, String safeStock, String totalStock) {
        return jdbc.queryForObject("""
                INSERT INTO material_item (category_id, code, name, spec, unit, unit_price, safe_stock, total_stock, location)
                VALUES (?, ?, ?, ?, '瓶', ?, ?, ?, 'A-01') RETURNING id
                """, Long.class, categoryId, uniq("M"), p + name, spec, new BigDecimal(price),
                safeStock == null ? null : new BigDecimal(safeStock), new BigDecimal(totalStock));
    }

    public Long batch(Long itemId, String qty, String price, LocalDate expire) {
        String code = uniq("B");
        return jdbc.queryForObject("""
                INSERT INTO stock_batch (item_id, batch_code, barcode, quantity, initial_quantity, unit_price, expire_date, location, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'A-01-01', 'ACTIVE') RETURNING id
                """, Long.class, itemId, code, "CZT:B:" + code, new BigDecimal(qty), new BigDecimal(qty), new BigDecimal(price), expire);
    }

    public Long project(String projectNo, String name, String type, String fundCode, Long ownerId, String budget) {
        return jdbc.queryForObject("""
                INSERT INTO project (project_no, name, type, fund_code, owner_id, budget_amount) VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, projectNo, name, type, fundCode, ownerId, budget == null ? null : new BigDecimal(budget));
    }

    public Long doc(String type, Long applicantId, String projectNo, String semesterCode, String usage) {
        return jdbc.queryForObject("""
                INSERT INTO stock_document (doc_no, doc_type, status, applicant_id, project_no, semester_code, usage)
                VALUES (?, ?, 'COMPLETED', ?, ?, ?, ?) RETURNING id
                """, Long.class, uniq(type), type, applicantId, projectNo, semesterCode, usage);
    }

    /** 写入一条事务; amount = qty × price(两位小数)。 */
    public Long txn(Long docId, Long batchId, String type, String qty, String price, Long userId,
                    String projectNo, String semesterCode, OffsetDateTime time) {
        BigDecimal q = new BigDecimal(qty);
        BigDecimal pr = new BigDecimal(price);
        return jdbc.queryForObject("""
                INSERT INTO stock_transaction (doc_id, batch_id, item_id, category_id, txn_type, qty, unit_price, amount,
                    balance_after, user_id, project_no, semester_code, usage, create_time)
                SELECT ?, b.id, b.item_id, i.category_id, ?, ?, ?, ?, 0, ?, ?, ?, '实验', ?
                FROM stock_batch b JOIN material_item i ON i.id = b.item_id WHERE b.id = ? RETURNING id
                """, Long.class, docId, type, q, pr, q.multiply(pr).setScale(2, java.math.RoundingMode.HALF_UP),
                userId, projectNo, semesterCode, time == null ? OffsetDateTime.now() : time, batchId);
    }
}
