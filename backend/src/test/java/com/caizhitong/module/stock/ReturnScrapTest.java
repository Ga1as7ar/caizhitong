package com.caizhitong.module.stock;

import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 归还(部分/超还/权限/幂等/月度额度回冲) + 报废。 */
class ReturnScrapTest extends StockTestBase {

    @Test
    void partialReturnAndOverReturn() throws Exception {
        Long item = newItem("10");
        Long b = seedBatch(item, "5", "10", null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("100"));
        String project = newProject(null);
        JsonNode out = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 5)), 200).get("data");
        long outDocId = out.get("id").asLong();
        long outTxnId = out.get("lines").get(0).get("id").asLong();
        assertThat(batchStatus(b)).isEqualTo("DEPLETED");

        // 可归还列表
        JsonNode ret = getJson("/api/v1/stock/returnable", bearer(student), 200).get("data");
        assertThat(ret.get("total").asLong()).isEqualTo(1);
        assertThat(ret.get("records").get(0).get("returnableQty").decimalValue()).isEqualByComparingTo("5");

        // 他人不能归还
        LoginUser other = newUser(Role.STUDENT, null);
        postJson("/api/v1/stock/return", bearer(other), Map.of("lines", List.of(Map.of("outTxnId", outTxnId, "qty", 1))), 403);

        JsonNode r1 = postJson("/api/v1/stock/return", bearer(student), Map.of("remark", "用剩", "attachments", List.of(99),
                "lines", List.of(Map.of("outTxnId", outTxnId, "qty", 2, "remark", "完好"))), 200).get("data");
        assertThat(r1.get("docType").asText()).isEqualTo("RETURN");
        assertThat(r1.get("refDocId").asLong()).isEqualTo(outDocId);
        assertThat(r1.get("attachments").get(0).asLong()).isEqualTo(99);
        JsonNode rt = r1.get("lines").get(0);
        assertThat(rt.get("refTxnId").asLong()).isEqualTo(outTxnId);
        assertThat(rt.get("projectNo").asText()).isEqualTo(project);
        assertThat(rt.get("usage").asText()).isEqualTo("实验课使用");
        assertThat(rt.get("balanceAfter").decimalValue()).isEqualByComparingTo("2");
        assertThat(rt.get("amount").decimalValue()).isEqualByComparingTo("20");
        assertThat(batchStatus(b)).isEqualTo("ACTIVE"); // DEPLETED 回加后恢复
        assertThat(totalStock(item)).isEqualByComparingTo("2");

        // 超还 4004 (剩余可还 3)
        JsonNode e = postJson("/api/v1/stock/return", bearer(student), Map.of("lines", List.of(Map.of("outTxnId", outTxnId, "qty", 3.5))), 409);
        assertThat(e.get("code").asInt()).isEqualTo(4004);
        // 同单两行合计超还也拦截
        assertThat(postJson("/api/v1/stock/return", bearer(student), Map.of("lines", List.of(
                Map.of("outTxnId", outTxnId, "qty", 2), Map.of("outTxnId", outTxnId, "qty", 2))), 409).get("code").asInt()).isEqualTo(4004);
        assertThat(totalStock(item)).isEqualByComparingTo("2");

        // 实验员代还剩余 3
        postJson("/api/v1/stock/return", tokenFor(Role.LAB_ADMIN), Map.of("lines", List.of(Map.of("outTxnId", outTxnId, "qty", 3))), 200);
        assertThat(jdbc.queryForObject("SELECT returned_qty FROM stock_transaction WHERE id = ?", BigDecimal.class, outTxnId)).isEqualByComparingTo("5");
        assertThat(getJson("/api/v1/stock/returnable", bearer(student), 200).get("data").get("total").asLong()).isZero();
        assertThat(totalStock(item)).isEqualByComparingTo("5");
        assertReconciled(item);

        // 归还冲减月度已领: 50 - 20 - 30 = 0, 可以再领 100
        postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 5)), 200);
        assertReconciled(item);
    }

    @Test
    void returnIdempotent() throws Exception {
        Long item = newItem("1");
        seedBatch(item, "10", "1", null);
        LoginUser student = newUser(Role.STUDENT, null);
        long txn = postJson("/api/v1/stock/outbound", bearer(student), outReq(newProject(null), line(item, 4)), 200)
                .get("data").get("lines").get(0).get("id").asLong();
        String body = om.writeValueAsString(Map.of("lines", List.of(Map.of("outTxnId", txn, "qty", 1))));
        long a = perform(post("/api/v1/stock/return").header("Authorization", bearer(student)).header("Idempotency-Key", "r-" + px)
                .contentType("application/json").content(body), 200).get("data").get("id").asLong();
        long c = perform(post("/api/v1/stock/return").header("Authorization", bearer(student)).header("Idempotency-Key", "r-" + px)
                .contentType("application/json").content(body), 200).get("data").get("id").asLong();
        assertThat(a).isEqualTo(c);
        assertThat(totalStock(item)).isEqualByComparingTo("7");
        assertReconciled(item);
    }

    @Test
    void scrapBatch() throws Exception {
        Long item = newItem("4");
        Long b1 = seedBatch(item, "10", "4", null);
        Long b2 = seedBatch(item, "6", "4", LocalDate.now().minusDays(3));
        jdbc.update("UPDATE stock_batch SET status = 'EXPIRED' WHERE id = ?", b2);
        String lab = tokenFor(Role.LAB_ADMIN);
        Map<String, Object> req = Map.of("reason", "破损", "attachments", List.of(5),
                "lines", List.of(Map.of("batchId", b1, "qty", 3), Map.of("batchId", b2, "qty", 6, "remark", "过期")));
        postJson("/api/v1/stock/scrap", tokenFor(Role.STUDENT), req, 403);
        postJson("/api/v1/stock/scrap", tokenFor(Role.PURCHASER), req, 403);
        JsonNode d = postJson("/api/v1/stock/scrap", lab, req, 200).get("data");
        assertThat(d.get("docType").asText()).isEqualTo("SCRAP");
        assertThat(d.get("totalQty").decimalValue()).isEqualByComparingTo("9");
        assertThat(d.get("totalAmount").decimalValue()).isEqualByComparingTo("36");
        assertThat(batchQty(b1)).isEqualByComparingTo("7");
        assertThat(batchStatus(b1)).isEqualTo("ACTIVE");
        assertThat(batchQty(b2)).isEqualByComparingTo("0");
        assertThat(batchStatus(b2)).isEqualTo("SCRAPPED");
        assertThat(totalStock(item)).isEqualByComparingTo("7");
        // 超量报废 4001, 已报废批次再报废 4003
        assertThat(postJson("/api/v1/stock/scrap", lab, Map.of("reason", "x", "lines", List.of(Map.of("batchId", b1, "qty", 8))), 409)
                .get("code").asInt()).isEqualTo(4001);
        assertThat(postJson("/api/v1/stock/scrap", lab, Map.of("reason", "x", "lines", List.of(Map.of("batchId", b2, "qty", 1))), 409)
                .get("code").asInt()).isEqualTo(4003);
        assertThat(totalStock(item)).isEqualByComparingTo("7");
        // 报废归零 -> SCRAPPED
        postJson("/api/v1/stock/scrap", lab, Map.of("reason", "全部报废", "lines", List.of(Map.of("batchId", b1, "qty", 7))), 200);
        assertThat(batchStatus(b1)).isEqualTo("SCRAPPED");
        assertThat(totalStock(item)).isEqualByComparingTo("0");
        assertReconciled(item);
    }
}
