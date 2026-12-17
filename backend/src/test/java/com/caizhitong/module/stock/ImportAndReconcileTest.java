package com.caizhitong.module.stock;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** Excel 入库导入 + 全流程对账。 */
class ImportAndReconcileTest extends StockTestBase {

    private static byte[] xlsx(List<List<Object>> rows) {
        List<List<String>> head = List.of(List.of("物料编码"), List.of("数量"), List.of("单价"), List.of("生产日期"),
                List.of("有效期"), List.of("货位"), List.of("供应商名称"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).sheet("s").doWrite(rows);
        return out.toByteArray();
    }

    @org.springframework.beans.factory.annotation.Autowired
    com.caizhitong.module.project.service.ProjectUsageCompactor compactor;

    @Test
    void importXlsxAllOrNothing() throws Exception {
        Long item = newItem("3");
        String code = itemCode(item);
        Long supplier = jdbc.queryForObject("INSERT INTO supplier(name) VALUES (?) RETURNING id", Long.class, px + "供应商");
        String lab = tokenFor(Role.LAB_ADMIN);

        List<List<Object>> bad = new ArrayList<>();
        bad.add(List.of(code, "5", "", "2026-01-01", "2027-01-01", "A1", px + "供应商"));
        bad.add(List.of("NOPE" + px, "abc", "", "", "", "", ""));
        JsonNode e = perform(multipart("/api/v1/stock/inbound/import").file(new MockMultipartFile("file", "in.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx(bad))).header("Authorization", lab), 400);
        assertThat(e.get("code").asInt()).isEqualTo(5004);
        assertThat(e.get("data").get("failed").asInt()).isEqualTo(1);
        assertThat(e.get("data").get("errors").get(0).get("row").asInt()).isEqualTo(3);
        assertThat(totalStock(item)).isEqualByComparingTo("0");

        List<List<Object>> good = new ArrayList<>();
        good.add(List.of(code, "5", "", "2026-01-01", "2027-01-01", "A1", px + "供应商"));
        good.add(List.of(code, "2.5", "4.2", "", "2028/6/30", "", ""));
        JsonNode d = perform(multipart("/api/v1/stock/inbound/import").file(new MockMultipartFile("file", "in.xlsx",
                "application/octet-stream", xlsx(good))).header("Authorization", lab), 200).get("data");
        assertThat(d.get("source").asText()).isEqualTo("IMPORT");
        assertThat(d.get("lines")).hasSize(2);
        assertThat(d.get("totalAmount").decimalValue()).isEqualByComparingTo("25.50"); // 5*3 + 2.5*4.2
        assertThat(totalStock(item)).isEqualByComparingTo("7.5");
        List<Map<String, Object>> batches = jdbc.queryForList("SELECT supplier_id, expire_date, location FROM stock_batch WHERE item_id = ? ORDER BY id", item);
        assertThat(((Number) batches.get(0).get("supplier_id")).longValue()).isEqualTo(supplier);
        assertThat(batches.get(1).get("expire_date").toString()).isEqualTo("2028-06-30");
        assertReconciled(item);
    }

    @Test
    void templateDownload() throws Exception {
        MvcResult r = mvc.perform(get("/api/v1/stock/inbound/import-template").header("Authorization", tokenFor(Role.PURCHASER))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(r.getResponse().getHeader("Content-Disposition")).contains("attachment");
        List<Map<Integer, String>> rows = EasyExcel.read(new ByteArrayInputStream(r.getResponse().getContentAsByteArray()))
                .sheet(0).headRowNumber(0).doReadSync();
        assertThat(rows.getFirst().values()).containsExactly("物料编码", "数量", "单价", "生产日期", "有效期", "货位", "供应商名称");
    }

    /** 混合操作后: 每个材料 SUM(batch.quantity)==total_stock, 且流水净额推导的结存与批次一致。 */
    @Test
    void reconcileAfterMixedOperations() throws Exception {
        Long item = newItem("2");
        String lab = tokenFor(Role.LAB_ADMIN);
        postJson("/api/v1/stock/inbound", lab, Map.of("lines", List.of(
                Map.of("itemId", item, "qty", 30, "expireDate", LocalDate.now().plusDays(20).toString()),
                Map.of("itemId", item, "qty", 20))), 200);
        LoginUser s = newUser(Role.STUDENT, new BigDecimal("100000"));
        String project = newProject(null);
        JsonNode out = postJson("/api/v1/stock/outbound", bearer(s), outReq(project, line(item, 35)), 200).get("data");
        for (JsonNode t : out.get("lines")) {
            postJson("/api/v1/stock/return", bearer(s), Map.of("lines", List.of(Map.of("outTxnId", t.get("id").asLong(), "qty", 1))), 200);
        }
        Long anyBatch = out.get("lines").get(0).get("batchId").asLong();
        postJson("/api/v1/stock/scrap", lab, Map.of("reason", "测试", "lines", List.of(Map.of("batchId", anyBatch, "qty", 1))), 200);
        long st = postJson("/api/v1/stocktakes", lab, Map.of("title", px + "对账"), 200).get("data").get("id").asLong();
        JsonNode lines = getJson("/api/v1/stocktakes/" + st, lab, 200).get("data").get("lines");
        for (JsonNode l : lines) {
            if (l.get("itemId").asLong() == item) {
                perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/stocktakes/" + st + "/lines/" + l.get("id").asLong())
                        .header("Authorization", lab).contentType("application/json").content("{\"actualQty\": 3}"), 200);
            }
        }
        postJson("/api/v1/stocktakes/" + st + "/complete", lab, Map.of(), 200);
        assertReconciled(item);
        // 由流水推导: IN - OUT + RETURN - SCRAP + ADJUST(带符号) == total_stock
        BigDecimal derived = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE txn_type WHEN 'IN' THEN qty WHEN 'RETURN' THEN qty WHEN 'ADJUST' THEN qty ELSE -qty END), 0)
                FROM stock_transaction WHERE item_id = ?
                """, BigDecimal.class, item);
        assertThat(derived).isEqualByComparingTo(totalStock(item));
        // 入库 30(早到期)+20; 领 35 → 0/15; 各还 1 → 1/16; 报废早到期批次 1 → 0(SCRAPPED);
        // 盘点只快照 ACTIVE 批次(16), 实盘 3 → 盘亏 13 → 最终 3
        assertThat(totalStock(item)).isEqualByComparingTo("3");

        // 月度领用聚合(user_month_usage)与按流水实时 SUM 的口径完全一致
        BigDecimal fromTxn = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN txn_type = 'OUT' THEN amount ELSE -amount END), 0)
                  FROM stock_transaction WHERE user_id = ? AND txn_type IN ('OUT','RETURN')
                   AND create_time >= date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai') AT TIME ZONE 'Asia/Shanghai'
                """, BigDecimal.class, s.id());
        BigDecimal fromAgg = jdbc.queryForObject("""
                SELECT COALESCE(SUM(out_amount - return_amount), 0) FROM user_month_usage
                 WHERE user_id = ? AND month = (date_trunc('month', now() AT TIME ZONE 'Asia/Shanghai'))::date
                """, BigDecimal.class, s.id());
        assertThat(fromAgg).isEqualByComparingTo(fromTxn).isEqualByComparingTo("66"); // 领 35×2 − 还 2×2

        // 项目聚合(project_usage, 触发器维护)与实时 SUM 口径一致
        BigDecimal projLive = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN r.txn_type = 'OUT' THEN r.amount ELSE -r.amount END), 0)
                  FROM stock_transaction r LEFT JOIN stock_transaction o ON o.id = r.ref_txn_id
                 WHERE r.txn_type IN ('OUT','RETURN')
                   AND CASE WHEN r.txn_type = 'OUT' THEN r.project_no ELSE COALESCE(o.project_no, r.project_no) END = ?
                """, BigDecimal.class, project);
        String aggSql = "SELECT SUM(out_amount) - SUM(return_amount) FROM project_usage WHERE project_no = ?";
        assertThat(jdbc.queryForObject(aggSql, BigDecimal.class, project))
                .isEqualByComparingTo(projLive).isEqualByComparingTo("66");
        // 定期合并后: 该项目只剩 1 行, 总额不变
        compactor.compact();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM project_usage WHERE project_no = ?", Integer.class, project)).isEqualTo(1);
        assertThat(jdbc.queryForObject(aggSql, BigDecimal.class, project)).isEqualByComparingTo("66");
    }
}
