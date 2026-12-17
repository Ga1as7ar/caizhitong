package com.caizhitong.module.purchase;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.module.alert.AlertService;
import com.caizhitong.module.support.Fixtures;
import com.caizhitong.module.support.ModuleTestBase;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PurchasePlanTest extends ModuleTestBase {
    @Autowired
    AlertService alertService;
    @Autowired
    ObjectMapper om;

    @Test
    void suggestQtyFormula() {
        assertThat(PurchasePlanService.suggestQty(new BigDecimal("10"), new BigDecimal("3"))).isEqualByComparingTo("17");
        assertThat(PurchasePlanService.suggestQty(new BigDecimal("10"), new BigDecimal("19.5"))).isEqualByComparingTo("1");
        assertThat(PurchasePlanService.suggestQty(new BigDecimal("2.5"), new BigDecimal("0.25"))).isEqualByComparingTo("4.75");
        assertThat(PurchasePlanService.suggestQty(null, BigDecimal.ZERO)).isEqualByComparingTo("1");
    }

    private JsonNode data(String body) throws Exception {
        return om.readTree(body).path("data");
    }

    @Test
    void fromAlertsStateMachineContractExport() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        Long cat = f.category(null, "采购类", new BigDecimal("10"));
        Long a1 = f.item(cat, "手套", "M", "1.50", null, "3");          // 建议 17
        Long a2 = f.item(cat, "口罩", null, "0.80", "4", "1.5");        // 建议 6.5
        alertService.evaluate(List.of(a1, a2));
        List<Long> alertIds = jdbc.queryForList("SELECT id FROM stock_alert WHERE item_id IN (?, ?) AND status = 'OPEN' ORDER BY item_id",
                Long.class, a1, a2);
        assertThat(alertIds).hasSize(2);
        String purchaser = tokenFor(Role.PURCHASER);

        JsonNode plan = data(mvc.perform(post("/api/v1/purchase-plans/from-alerts").header("Authorization", purchaser)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("alertIds", alertIds, "title", "十一月补货"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id = plan.path("id").asLong();
        assertThat(plan.path("status").asText()).isEqualTo("DRAFT");
        assertThat(plan.path("planNo").asText()).startsWith("PP");
        assertThat(plan.path("title").asText()).isEqualTo("十一月补货");
        Map<Long, JsonNode> lines = new java.util.HashMap<>();
        plan.path("lines").forEach(n -> lines.put(n.path("itemId").asLong(), n));
        assertThat(lines.get(a1).path("qty").decimalValue()).isEqualByComparingTo("17");
        assertThat(lines.get(a1).path("amount").decimalValue()).isEqualByComparingTo("25.50");
        assertThat(lines.get(a2).path("qty").decimalValue()).isEqualByComparingTo("6.5");
        assertThat(lines.get(a2).path("amount").decimalValue()).isEqualByComparingTo("5.20");
        assertThat(plan.path("totalAmount").decimalValue()).isEqualByComparingTo("30.70");

        // 修改草稿
        mvc.perform(put("/api/v1/purchase-plans/" + id).header("Authorization", purchaser).contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("title", "十一月补货(改)", "lines", List.of(
                                Map.of("itemId", a1, "qty", 20, "estPrice", 1.5, "alertId", alertIds.get(0)),
                                Map.of("itemId", a2, "qty", 10, "estPrice", 0.8, "alertId", alertIds.get(1)))))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalAmount").value(38.0));

        // 非法流转
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ORDERED\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4005));
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SUBMITTED\"}")).andExpect(status().isOk());
        // 提交后不可修改
        mvc.perform(put("/api/v1/purchase-plans/" + id).header("Authorization", purchaser).contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("title", "x", "lines", List.of(Map.of("itemId", a1, "qty", 1, "estPrice", 1))))))
                .andExpect(status().isConflict());
        // 采购员不能审批
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"APPROVED\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", tokenFor(Role.TEACHER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"APPROVED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.approverName").value("测试教师/PI"));
        // 教师不能下单
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", tokenFor(Role.TEACHER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ORDERED\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ORDERED\"}")).andExpect(status().isOk());

        // 合同关联
        Long fileId = jdbc.queryForObject("""
                INSERT INTO sys_file (bucket, object_key, original_name, content_type, size_bytes, biz_type)
                VALUES ('local', 'CONTRACT/x.pdf', '合同.pdf', 'application/pdf', 10, 'CONTRACT') RETURNING id
                """, Long.class);
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/contract").header("Authorization", purchaser)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fileId\":" + fileId + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.contractFileId").value(fileId));

        // 到货 → 关联预警 RESOLVED(库存仍不足时 evaluate 会重新产生新的预警)
        jdbc.update("UPDATE material_item SET total_stock = 100 WHERE id IN (?, ?)", a1, a2);
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"RECEIVED\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT status FROM stock_alert WHERE id IN (?, ?)", String.class, alertIds.get(0), alertIds.get(1)))
                .containsOnly("RESOLVED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_alert WHERE item_id IN (?, ?) AND status <> 'RESOLVED'",
                Integer.class, a1, a2)).isZero();
        mvc.perform(post("/api/v1/purchase-plans/" + id + "/status").header("Authorization", purchaser)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}")).andExpect(status().isConflict());

        // 导出 xlsx
        byte[] xlsx = mvc.perform(get("/api/v1/purchase-plans/" + id + "/export").header("Authorization", purchaser))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Map<Integer, String>> rows = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(rows).hasSize(3 + 2 + 1);
        assertThat(rows.get(0).get(0)).contains("十一月补货(改)");
        assertThat(new BigDecimal(rows.getLast().get(9).replace(",", ""))).isEqualByComparingTo("38.00");

        mvc.perform(get("/api/v1/purchase-plans").param("status", "RECEIVED").header("Authorization", purchaser))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").isNumber());
        mvc.perform(get("/api/v1/purchase-plans").header("Authorization", tokenFor(Role.STUDENT))).andExpect(status().isForbidden());
    }
}
