package com.caizhitong.module.project;

import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.security.Role;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProjectControllerTest extends ModuleTestSupport {

    private Map<String, Object> projectReq(String no) {
        Map<String, Object> m = new HashMap<>();
        m.put("projectNo", no);
        m.put("name", "材料表征实验" + no);
        m.put("type", "TEACHING");
        m.put("courseCode", "MSE101");
        m.put("budgetAmount", 10000);
        m.put("ownerId", userIdOf(Role.TEACHER));
        return m;
    }

    /** 直接写入一张单据 + 一条事务, 返回事务 id。 */
    private long insertTxn(long itemId, long batchId, long categoryId, long userId, String type, String projectNo,
                           BigDecimal amount, Long refTxnId) {
        Long docId = jdbc.queryForObject("""
                INSERT INTO stock_document (doc_no, doc_type, applicant_id, project_no, total_amount)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, Long.class, uniq("D"), type, userId, projectNo, amount);
        return jdbc.queryForObject("""
                INSERT INTO stock_transaction (doc_id, batch_id, item_id, category_id, txn_type, qty, unit_price, amount,
                                               balance_after, user_id, project_no, ref_txn_id)
                VALUES (?, ?, ?, ?, ?, 1, ?, ?, 0, ?, ?, ?) RETURNING id
                """, Long.class, docId, batchId, itemId, categoryId, type, amount, amount, userId, projectNo, refTxnId);
    }

    @Test
    void crudAndUsedAmount() throws Exception {
        String teacher = tokenFor(Role.TEACHER);
        String no = uniq("PJ").toUpperCase();
        postJson("/api/v1/projects", tokenFor(Role.STUDENT), projectReq(no)).andExpect(status().isForbidden());
        long id = data(postJson("/api/v1/projects", teacher, projectReq(no))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usedAmount").value(0))
                .andExpect(jsonPath("$.data.ownerName").value("测试教师/PI"))).path("id").asLong();
        postJson("/api/v1/projects", teacher, projectReq(no)).andExpect(status().isConflict());

        // 构造库存事务: OUT 100 + OUT 50 - RETURN 30(RETURN 不带项目号, 通过 ref_txn_id 回溯) = 120
        long cat = jdbc.queryForObject("INSERT INTO material_category (parent_id, name) VALUES (0, ?) RETURNING id", Long.class, uniq("c"));
        long item = jdbc.queryForObject("INSERT INTO material_item (category_id, code, name) VALUES (?, ?, 'x') RETURNING id",
                Long.class, cat, uniq("M"));
        long batch = jdbc.queryForObject("INSERT INTO stock_batch (item_id, batch_code, barcode) VALUES (?, ?, 'b') RETURNING id",
                Long.class, item, uniq("B"));
        long user = userIdOf(Role.STUDENT);
        long out1 = insertTxn(item, batch, cat, user, "OUT", no, new BigDecimal("100.00"), null);
        insertTxn(item, batch, cat, user, "OUT", no, new BigDecimal("50.00"), null);
        insertTxn(item, batch, cat, user, "RETURN", null, new BigDecimal("30.00"), out1);
        insertTxn(item, batch, cat, user, "OUT", uniq("OTHER"), new BigDecimal("999.00"), null);

        String student = tokenFor(Role.STUDENT);
        getJson("/api/v1/projects?keyword=" + no, student)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].usedAmount").value(120.00))
                .andExpect(jsonPath("$.data.records[0].budgetAmount").value(10000));
        getJson("/api/v1/projects/" + id, student).andExpect(jsonPath("$.data.usedAmount").value(120.00));
        getJson("/api/v1/projects/options?keyword=" + no, student)
                .andExpect(jsonPath("$.data[0].projectNo").value(no))
                .andExpect(jsonPath("$.data[0].courseCode").value("MSE101"));

        // 已有领用记录不能改项目号
        Map<String, Object> upd = projectReq(no + "X");
        putJson("/api/v1/projects/" + id, teacher, upd).andExpect(status().isConflict());
        upd = projectReq(no);
        upd.put("name", "新名称");
        upd.put("enabled", false);
        putJson("/api/v1/projects/" + id, teacher, upd)
                .andExpect(jsonPath("$.data.name").value("新名称"))
                .andExpect(jsonPath("$.data.enabled").value(false));
        // 停用后不出现在 options
        getJson("/api/v1/projects/options?keyword=" + no, student).andExpect(jsonPath("$.data.length()").value(0));
        deleteReq("/api/v1/projects/" + id, teacher).andExpect(status().isOk());
        getJson("/api/v1/projects/" + id, student).andExpect(status().isNotFound());
    }

    @Test
    void semesters() throws Exception {
        String guest = tokenFor(Role.GUEST);
        getJson("/api/v1/semesters", guest).andExpect(status().isOk());
        getJson("/api/v1/semesters/current", guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isCurrent").value(true));

        String admin = tokenFor(Role.ADMIN);
        String code = "2090-2091-" + (1 + (int) (Math.random() * 3));
        jdbc.update("DELETE FROM semester WHERE code = ?", code);
        Map<String, Object> req = new HashMap<>(Map.of("code", code, "name", "测试学期",
                "startDate", "2090-09-01", "endDate", "2091-01-20", "isCurrent", false));
        postJson("/api/v1/semesters", tokenFor(Role.TEACHER), req).andExpect(status().isForbidden());
        long id = data(postJson("/api/v1/semesters", admin, req).andExpect(status().isOk())).path("id").asLong();
        req.put("endDate", "2090-01-01");
        putJson("/api/v1/semesters/" + id, admin, req).andExpect(status().isBadRequest());
        req.put("code", "bad");
        postJson("/api/v1/semesters", admin, req).andExpect(status().isBadRequest());
        deleteReq("/api/v1/semesters/" + id, admin).andExpect(status().isOk());
    }
}
