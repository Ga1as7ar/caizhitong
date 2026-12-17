package com.caizhitong.module.stock;

import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 盘点: 类目子树快照、逐行/扫码录入、盘盈盘亏调整后库存正确。 */
class StocktakeTest extends StockTestBase {

    @Test
    void stocktakeGainAndLoss() throws Exception {
        Long root = newCategory(null, "盘点根");
        Long child = newCategory(root, "盘点子");
        Long outside = newCategory(null, "范围外");
        Long itemA = newItem(child, "2");
        Long itemB = newItem(root, "5");
        Long itemC = newItem(outside, "1");
        Long a1 = seedBatch(itemA, "10", "2", null);
        Long a2 = seedBatch(itemA, "4", "2", null);
        Long b1 = seedBatch(itemB, "8", "5", null);
        seedBatch(itemC, "3", "1", null);
        String lab = tokenFor(Role.LAB_ADMIN);
        postJson("/api/v1/stocktakes", tokenFor(Role.STUDENT), Map.of("title", "x"), 403);

        JsonNode st = postJson("/api/v1/stocktakes", lab, Map.of("title", px + "月度盘点", "categoryId", root), 200).get("data");
        long id = st.get("id").asLong();
        assertThat(st.get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(st.get("totalLines").asInt()).isEqualTo(3); // 含子类目, 不含范围外
        assertThat(st.get("categoryName").asText()).isEqualTo(px + "盘点根");
        JsonNode lines = st.get("lines");
        long lineA1 = lineOf(lines, a1).get("id").asLong();
        assertThat(lineOf(lines, a1).get("bookQty").decimalValue()).isEqualByComparingTo("10");

        // 逐行录入: a1 盘亏 3
        JsonNode l = perform(put("/api/v1/stocktakes/" + id + "/lines/" + lineA1).header("Authorization", lab)
                .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(Map.of("actualQty", 7, "remark", "少了"))), 200).get("data");
        assertThat(l.get("diffQty").decimalValue()).isEqualByComparingTo("-3");
        assertThat(l.get("checkedByName").asText()).isNotBlank();
        // 扫码录入: b1 盘盈 2
        String b1Code = jdbc.queryForObject("SELECT batch_code FROM stock_batch WHERE id = ?", String.class, b1);
        JsonNode sl = postJson("/api/v1/stocktakes/" + id + "/scan", lab, Map.of("code", "CZT:B:" + b1Code, "actualQty", 10), 200).get("data");
        assertThat(sl.get("diffQty").decimalValue()).isEqualByComparingTo("2");
        // 不在范围内的批次
        postJson("/api/v1/stocktakes/" + id + "/scan", lab, Map.of("code", "CZT:I:" + itemCode(itemA), "actualQty", 1), 404);
        // a2 未盘 -> 不调整

        JsonNode detail = getJson("/api/v1/stocktakes/" + id, lab, 200).get("data");
        assertThat(detail.get("checkedLines").asInt()).isEqualTo(2);
        assertThat(detail.get("diffLines").asInt()).isEqualTo(2);

        JsonNode done = postJson("/api/v1/stocktakes/" + id + "/complete", lab, Map.of(), 200).get("data");
        assertThat(done.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.get("finishedAt").asText()).isNotBlank();
        long adjId = done.get("adjustDocId").asLong();
        assertThat(batchQty(a1)).isEqualByComparingTo("7");
        assertThat(batchQty(a2)).isEqualByComparingTo("4");
        assertThat(batchQty(b1)).isEqualByComparingTo("10");
        assertThat(totalStock(itemA)).isEqualByComparingTo("11");
        assertThat(totalStock(itemB)).isEqualByComparingTo("10");
        assertReconciled(itemA);
        assertReconciled(itemB);

        JsonNode adj = getJson("/api/v1/stock/documents/" + adjId, lab, 200).get("data");
        assertThat(adj.get("docType").asText()).isEqualTo("ADJUST");
        assertThat(adj.get("lines")).hasSize(2);
        JsonNode loss = byBatch(adj.get("lines"), a1);
        assertThat(loss.get("qty").decimalValue()).isEqualByComparingTo("-3");
        assertThat(loss.get("amount").decimalValue()).isEqualByComparingTo("-6");
        assertThat(loss.get("balanceAfter").decimalValue()).isEqualByComparingTo("7");
        assertThat(loss.get("remark").asText()).contains("盘亏");
        JsonNode gain = byBatch(adj.get("lines"), b1);
        assertThat(gain.get("qty").decimalValue()).isEqualByComparingTo("2");
        assertThat(gain.get("remark").asText()).contains("盘盈");
        assertThat(adj.get("totalQty").decimalValue()).isEqualByComparingTo("-1");
        assertThat(adj.get("totalAmount").decimalValue()).isEqualByComparingTo("4"); // -6 + 10

        // 已完成不可再操作
        assertThat(postJson("/api/v1/stocktakes/" + id + "/complete", lab, Map.of(), 409).get("code").asInt()).isEqualTo(4007);
        assertThat(postJson("/api/v1/stocktakes/" + id + "/cancel", lab, Map.of(), 409).get("code").asInt()).isEqualTo(4007);
    }

    @Test
    void stocktakeUsesCurrentBookQtyAndHandlesDepletion() throws Exception {
        Long item = newItem("1");
        Long b = seedBatch(item, "10", "1", null);
        String lab = tokenFor(Role.LAB_ADMIN);
        JsonNode st = postJson("/api/v1/stocktakes", lab, Map.of("title", px + "全库"), 200).get("data");
        long id = st.get("id").asLong();
        long lineId = lineOf(st.get("lines"), b).get("id").asLong();
        // 盘点期间领用 4 (账面 6), 实盘 6 -> 无需调整
        LoginUser t = newUser(Role.TEACHER, null);
        postJson("/api/v1/stock/outbound", bearer(t), outReq(newProject(null), line(item, 4)), 200);
        perform(put("/api/v1/stocktakes/" + id + "/lines/" + lineId).header("Authorization", lab)
                .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(Map.of("actualQty", 0))), 200);
        JsonNode done = postJson("/api/v1/stocktakes/" + id + "/complete", lab, Map.of(), 200).get("data");
        // 实盘 0 vs 当前账面 6 -> 盘亏 6, 批次 DEPLETED
        assertThat(done.get("adjustDocId").asLong()).isPositive();
        assertThat(batchQty(b)).isEqualByComparingTo("0");
        assertThat(batchStatus(b)).isEqualTo("DEPLETED");
        assertThat(totalStock(item)).isEqualByComparingTo("0");
        assertReconciled(item);

        // 作废盘点不调整库存
        Long b2 = seedBatch(item, "5", "1", null);
        JsonNode st2 = postJson("/api/v1/stocktakes", lab, Map.of("title", px + "作废"), 200).get("data");
        long id2 = st2.get("id").asLong();
        perform(put("/api/v1/stocktakes/" + id2 + "/lines/" + lineOf(st2.get("lines"), b2).get("id").asLong()).header("Authorization", lab)
                .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(Map.of("actualQty", 1))), 200);
        assertThat(postJson("/api/v1/stocktakes/" + id2 + "/cancel", lab, Map.of(), 200).get("data").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(batchQty(b2)).isEqualByComparingTo("5");
        assertThat(getJson("/api/v1/stocktakes?status=CANCELLED&size=500", lab, 200).get("data").get("total").asLong()).isPositive();
        assertReconciled(item);
        assertThat(BigDecimal.ZERO).isNotNull();
    }

    private static JsonNode lineOf(JsonNode lines, Long batchId) {
        for (JsonNode n : lines) if (n.get("batchId").asLong() == batchId) return n;
        throw new AssertionError("no line for batch " + batchId);
    }
}
