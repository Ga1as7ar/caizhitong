package com.caizhitong.module.stock;

import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.InboundReq;
import com.caizhitong.module.stock.inbound.InboundService;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 入库 + 领用(FEFO/库存不足/过期/限额/幂等)。 */
class InboundOutboundTest extends StockTestBase {

    @Autowired
    InboundService inboundService;

    @Test
    void inboundCreatesBatchesAndTotalStock() throws Exception {
        Long item = newItem("12.50");
        String admin = tokenFor(Role.LAB_ADMIN);
        Map<String, Object> body = Map.of("remark", "采购入库", "attachments", List.of(11, 12), "lines", List.of(
                Map.of("itemId", item, "qty", 10, "expireDate", "2030-01-01", "location", "A-01"),
                Map.of("itemId", item, "qty", 5.5, "unitPrice", 20, "barcode", "6901234567890" + px)));
        JsonNode r = postJson("/api/v1/stock/inbound", admin, body, 200);
        JsonNode d = r.get("data");
        assertThat(d.get("docType").asText()).isEqualTo("IN");
        assertThat(d.get("docNo").asText()).startsWith("IN");
        assertThat(d.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(d.get("totalQty").decimalValue()).isEqualByComparingTo("15.5");
        // 10*12.50 + 5.5*20 = 125 + 110
        assertThat(d.get("totalAmount").decimalValue()).isEqualByComparingTo("235.00");
        assertThat(d.get("attachments")).hasSize(2);
        assertThat(d.get("lines")).hasSize(2);
        JsonNode l0 = d.get("lines").get(0);
        assertThat(l0.get("txnType").asText()).isEqualTo("IN");
        assertThat(l0.get("balanceAfter").decimalValue()).isEqualByComparingTo("10");
        assertThat(l0.get("unitPrice").decimalValue()).isEqualByComparingTo("12.50");
        assertThat(l0.get("batchCode").asText()).startsWith("B");
        assertThat(l0.get("userName").asText()).isNotBlank();

        assertThat(totalStock(item)).isEqualByComparingTo("15.5");
        List<Map<String, Object>> batches = jdbc.queryForList("SELECT * FROM stock_batch WHERE item_id = ? ORDER BY id", item);
        assertThat(batches).hasSize(2);
        assertThat(batches.get(0).get("barcode")).isEqualTo("CZT:B:" + batches.get(0).get("batch_code"));
        assertThat(batches.get(0).get("location")).isEqualTo("A-01");
        assertThat(batches.get(1).get("barcode")).isEqualTo("6901234567890" + px);
        assertThat((BigDecimal) batches.get(1).get("initial_quantity")).isEqualByComparingTo("5.5");
        assertReconciled(item);
    }

    @Test
    void inboundValidationAndPermission() throws Exception {
        Long item = newItem("1");
        Map<String, Object> body = Map.of("lines", List.of(Map.of("itemId", item, "qty", 1)));
        postJson("/api/v1/stock/inbound", tokenFor(Role.STUDENT), body, 403);
        postJson("/api/v1/stock/inbound", tokenFor(Role.PURCHASER), body, 200);
        JsonNode bad = postJson("/api/v1/stock/inbound", tokenFor(Role.LAB_ADMIN),
                Map.of("lines", List.of(Map.of("itemId", 999999999L, "qty", 1))), 400);
        assertThat(bad.get("code").asInt()).isEqualTo(1001);
        assertThat(bad.get("data").get(0).get("row").asInt()).isEqualTo(1);
    }

    @Test
    void fefoSplitsAcrossBatches() throws Exception {
        Long item = newItem("2");
        Long late = seedBatch(item, "10", "3.00", LocalDate.now().plusDays(300));
        Long early = seedBatch(item, "4", "2.00", LocalDate.now().plusDays(10));
        Long noExpire = seedBatch(item, "100", "1.00", null);
        Long expired = seedBatch(item, "50", "1.00", LocalDate.now().minusDays(1));
        LoginUser teacher = newUser(Role.TEACHER, null);
        String project = newProject(null);

        JsonNode r = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, 12)), 200);
        JsonNode d = r.get("data");
        assertThat(d.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(d.get("lines")).hasSize(2);
        // 先到期先出: early 4 个 + late 8 个(明细按 batchId 升序记账, 这里按批次查找)
        JsonNode le = byBatch(d.get("lines"), early);
        JsonNode ll = byBatch(d.get("lines"), late);
        assertThat(le.get("qty").decimalValue()).isEqualByComparingTo("4");
        assertThat(le.get("balanceAfter").decimalValue()).isEqualByComparingTo("0");
        assertThat(ll.get("qty").decimalValue()).isEqualByComparingTo("8");
        assertThat(ll.get("balanceAfter").decimalValue()).isEqualByComparingTo("2");
        assertThat(d.get("totalAmount").decimalValue()).isEqualByComparingTo("32.00"); // 4*2 + 8*3
        assertThat(d.get("lines").get(0).get("projectNo").asText()).isEqualTo(project);
        assertThat(d.get("lines").get(0).get("usage").asText()).isEqualTo("实验课使用");
        assertThat(le.get("returnableQty").decimalValue()).isEqualByComparingTo("4");
        assertThat(batchStatus(early)).isEqualTo("DEPLETED");
        assertThat(batchQty(noExpire)).isEqualByComparingTo("100");
        assertThat(batchQty(expired)).isEqualByComparingTo("50");
        assertThat(totalStock(item)).isEqualByComparingTo("152");
        assertReconciled(item);

        // 过期批次指定领用 -> 4003
        JsonNode e = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, expired, 1)), 409);
        assertThat(e.get("code").asInt()).isEqualTo(4003);
    }

    @Test
    void insufficientStockReturns4001AndNothingChanges() throws Exception {
        Long item = newItem("1");
        Long b = seedBatch(item, "5", "1", null);
        LoginUser teacher = newUser(Role.TEACHER, null);
        String project = newProject(null);
        JsonNode e = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, 6)), 409);
        assertThat(e.get("code").asInt()).isEqualTo(4001);
        assertThat(e.get("data").get(0).get("itemId").asLong()).isEqualTo(item);
        JsonNode e2 = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, b, 5.001)), 409);
        assertThat(e2.get("code").asInt()).isEqualTo(4001);
        // 同一单内两行合计超过批次库存也要拦截
        JsonNode e3 = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, b, 3), line(item, 3)), 409);
        assertThat(e3.get("code").asInt()).isEqualTo(4001);
        assertThat(batchQty(b)).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_transaction WHERE item_id = ?", Long.class, item)).isZero();
        assertReconciled(item);
    }

    @Test
    void projectMustExistAndBeEnabled() throws Exception {
        Long item = newItem("1");
        seedBatch(item, "5", "1", null);
        LoginUser teacher = newUser(Role.TEACHER, null);
        postJson("/api/v1/stock/outbound", bearer(teacher), outReq("NOPE" + px, line(item, 1)), 404);
        String p = newProject(null);
        jdbc.update("UPDATE project SET enabled = FALSE WHERE project_no = ?", p);
        refCache.invalidateAll(); // 直接改库绕过了业务服务, 手动失效基础资料缓存
        postJson("/api/v1/stock/outbound", bearer(teacher), outReq(p, line(item, 1)), 400);
    }

    @Test
    void semesterDefaultsToCurrent() throws Exception {
        String code = px.substring(0, 6) + "-S";
        jdbc.update("UPDATE semester SET is_current = FALSE");
        jdbc.update("INSERT INTO semester(code,name,start_date,end_date,is_current) VALUES (?,?,?,?,TRUE)",
                code, "测试学期", LocalDate.now().minusDays(30), LocalDate.now().plusDays(60));
        refCache.invalidateAll();
        try {
            Long item = newItem("1");
            seedBatch(item, "5", "1", null);
            LoginUser teacher = newUser(Role.TEACHER, null);
            JsonNode d = postJson("/api/v1/stock/outbound", bearer(teacher), outReq(newProject(null), line(item, 1)), 200).get("data");
            assertThat(d.get("semesterCode").asText()).isEqualTo(code);
            assertThat(d.get("lines").get(0).get("semesterCode").asText()).isEqualTo(code);
        } finally {
            jdbc.update("UPDATE semester SET is_current = FALSE WHERE code = ?", code);
            refCache.invalidateAll();
        }
    }

    @Test
    void monthlyQuotaExceeded4002() throws Exception {
        Long item = newItem("100");
        seedBatch(item, "100", "100", null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("450"));
        String project = newProject(null);
        postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 3)), 200); // 300
        // 300 + 200 > 450
        JsonNode e = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 2)), 409);
        assertThat(e.get("code").asInt()).isEqualTo(4002);
        // 预检返回 problems, 不落库
        JsonNode c = postJson("/api/v1/stock/outbound/check", bearer(student), outReq(project, line(item, 2)), 200).get("data");
        assertThat(c.get("ok").asBoolean()).isFalse();
        assertThat(c.get("monthUsedAmount").decimalValue()).isEqualByComparingTo("300");
        assertThat(c.get("monthlyQuota").decimalValue()).isEqualByComparingTo("450");
        assertThat(c.get("totalAmount").decimalValue()).isEqualByComparingTo("200");
        assertThat(c.get("problems")).isNotEmpty();
        // 刚好到限额允许
        postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 1.5)), 200);
        // 教师不受限额
        LoginUser teacher = newUser(Role.TEACHER, new BigDecimal("1"));
        postJson("/api/v1/stock/outbound", bearer(teacher), outReq(project, line(item, 10)), 200);
        assertReconciled(item);
    }

    @Test
    void checkDoesNotPersist() throws Exception {
        Long item = newItem("10");
        Long b = seedBatch(item, "5", "10", null);
        LoginUser student = newUser(Role.STUDENT, null);
        JsonNode c = postJson("/api/v1/stock/outbound/check", bearer(student), outReq(newProject(null), line(item, 9)), 200).get("data");
        assertThat(c.get("ok").asBoolean()).isFalse();
        assertThat(c.get("problems").get(0).get("message").asText()).contains("库存不足");
        JsonNode ok = postJson("/api/v1/stock/outbound/check", bearer(student), outReq(newProject(null), line(item, 2)), 200).get("data");
        assertThat(ok.get("ok").asBoolean()).isTrue();
        assertThat(ok.get("needApproval").asBoolean()).isFalse();
        assertThat(batchQty(b)).isEqualByComparingTo("5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_document WHERE applicant_id = ?", Long.class, student.id())).isZero();
    }

    @Test
    void idempotencyKeyCreatesSingleDoc() throws Exception {
        Long item = newItem("1");
        seedBatch(item, "100", "1", null);
        LoginUser student = newUser(Role.STUDENT, null);
        String project = newProject(null);
        String key = "idem-" + px;
        var req = outReq(project, line(item, 2));
        JsonNode first = perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/stock/outbound")
                .header("Authorization", bearer(student)).header("Idempotency-Key", key)
                .contentType("application/json").content(om.writeValueAsString(req)), 200).get("data");
        JsonNode second = perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/stock/outbound")
                .header("Authorization", bearer(student)).header("Idempotency-Key", key)
                .contentType("application/json").content(om.writeValueAsString(req)), 200).get("data");
        assertThat(second.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(second.get("docNo").asText()).isEqualTo(first.get("docNo").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_document WHERE applicant_id = ?", Long.class, student.id())).isEqualTo(1L);
        assertThat(totalStock(item)).isEqualByComparingTo("98");
        assertReconciled(item);
    }

    @Test
    void concurrentIdempotentSubmitsCreateOneDoc() throws Exception {
        Long item = newItem("1");
        seedBatch(item, "100", "1", null);
        LoginUser student = newUser(Role.STUDENT, null);
        String project = newProject(null);
        String key = "cidem-" + px;
        var req = outReq(project, line(item, 3));
        int n = 8;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        var start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<Long>> fs = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            fs.add(pool.submit(() -> {
                start.await();
                return perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/stock/outbound")
                        .header("Authorization", bearer(student)).header("Idempotency-Key", key)
                        .contentType("application/json").content(om.writeValueAsString(req)), 200).get("data").get("id").asLong();
            }));
        }
        start.countDown();
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (var f : fs) ids.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(ids).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_document WHERE applicant_id = ?", Long.class, student.id())).isEqualTo(1L);
        assertThat(totalStock(item)).isEqualByComparingTo("97");
        assertReconciled(item);
    }

    @Test
    void serviceLevelInboundRejectsBadScale() {
        Long item = newItem("1");
        InboundReq req = new InboundReq();
        InboundReq.Line l = new InboundReq.Line();
        l.setItemId(item);
        l.setQty(new BigDecimal("1.0001"));
        req.getLines().add(l);
        LoginUser admin = newUser(Role.LAB_ADMIN, null);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> inboundService.inbound(req, admin))
                .isInstanceOf(com.caizhitong.common.exception.BizException.class);
        l.setQty(new BigDecimal("1.5"));
        DocDetailVO d = inboundService.inbound(req, admin);
        assertThat(d.getLines()).hasSize(1);
        assertReconciled(item);
    }
}
