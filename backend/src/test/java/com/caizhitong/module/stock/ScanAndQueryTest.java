package com.caizhitong.module.stock;

import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 扫码解析四种码 + 单据/流水查询权限。 */
class ScanAndQueryTest extends StockTestBase {

    private JsonNode scan(String code, int status) throws Exception {
        return perform(get("/api/v1/scan/resolve").param("code", code).header("Authorization", tokenFor(Role.GUEST)), status);
    }

    @Test
    void resolveFourKindsOfCode() throws Exception {
        Long item = newItem("3");
        Long b1 = seedBatch(item, "5", "3", LocalDate.now().plusDays(100));
        Long b2 = seedBatch(item, "5", "3", LocalDate.now().plusDays(10));
        String batchCode = jdbc.queryForObject("SELECT batch_code FROM stock_batch WHERE id = ?", String.class, b1);
        String vendor = "69" + px + "0001";
        jdbc.update("UPDATE stock_batch SET barcode = ? WHERE id = ?", vendor, b2);
        String itemCode = itemCode(item);

        JsonNode r1 = scan("CZT:B:" + batchCode, 200).get("data");
        assertThat(r1.get("type").asText()).isEqualTo("BATCH");
        assertThat(r1.get("batch").get("id").asLong()).isEqualTo(b1);
        assertThat(r1.get("item").get("id").asLong()).isEqualTo(item);
        // FEFO: b2 先到期排第一
        assertThat(r1.get("availableBatches").get(0).get("id").asLong()).isEqualTo(b2);
        assertThat(r1.get("availableBatches")).hasSize(2);

        JsonNode r2 = scan("CZT:I:" + itemCode, 200).get("data");
        assertThat(r2.get("type").asText()).isEqualTo("ITEM");
        assertThat(r2.has("batch")).isFalse();
        assertThat(r2.get("item").get("code").asText()).isEqualTo(itemCode);

        assertThat(scan(batchCode, 200).get("data").get("batch").get("id").asLong()).isEqualTo(b1);
        assertThat(scan(itemCode, 200).get("data").get("type").asText()).isEqualTo("ITEM");
        JsonNode r5 = scan(vendor, 200).get("data");
        assertThat(r5.get("type").asText()).isEqualTo("BATCH");
        assertThat(r5.get("batch").get("id").asLong()).isEqualTo(b2);

        assertThat(scan("UNKNOWN-" + px, 404).get("code").asInt()).isEqualTo(4006);
        assertThat(scan("CZT:B:NOPE" + px, 404).get("code").asInt()).isEqualTo(4006);
    }

    @Test
    void studentOnlySeesOwnDocuments() throws Exception {
        Long item = newItem("1");
        seedBatch(item, "100", "1", null);
        String project = newProject(null);
        LoginUser s1 = newUser(Role.STUDENT, null);
        LoginUser s2 = newUser(Role.STUDENT, null);
        long d1 = postJson("/api/v1/stock/outbound", bearer(s1), outReq(project, line(item, 1)), 200).get("data").get("id").asLong();
        long d2 = postJson("/api/v1/stock/outbound", bearer(s2), outReq(project, line(item, 2)), 200).get("data").get("id").asLong();

        // 学生即使传 applicantId=他人 也只能看到自己
        JsonNode page = getJson("/api/v1/stock/documents?projectNo=" + project + "&applicantId=" + s2.id(), bearer(s1), 200).get("data");
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("records").get(0).get("id").asLong()).isEqualTo(d1);
        assertThat(page.get("records").get(0).get("applicantName").asText()).isEqualTo(s1.name());
        getJson("/api/v1/stock/documents/" + d2, bearer(s1), 404);
        assertThat(getJson("/api/v1/stock/documents/" + d1, bearer(s1), 200).get("data").get("lines")).hasSize(1);

        JsonNode txns = getJson("/api/v1/stock/transactions?itemId=" + item + "&userId=" + s2.id(), bearer(s1), 200).get("data");
        assertThat(txns.get("total").asLong()).isEqualTo(1);
        assertThat(txns.get("records").get(0).get("userId").asLong()).isEqualTo(s1.id());

        // 实验员可看全部; 流水含 谁/何时/多少/用途
        JsonNode all = getJson("/api/v1/stock/transactions?itemId=" + item + "&txnType=OUT&from=" + LocalDate.now().minusDays(1) + "&to=" + LocalDate.now().plusDays(1),
                tokenFor(Role.LAB_ADMIN), 200).get("data");
        assertThat(all.get("total").asLong()).isEqualTo(2);
        JsonNode t = all.get("records").get(0);
        assertThat(t.get("userName").asText()).isNotBlank();
        assertThat(t.get("createTime").asText()).isNotBlank();
        assertThat(t.get("usage").asText()).isEqualTo("实验课使用");
        assertThat(t.get("itemCode").asText()).isEqualTo(itemCode(item));
        assertThat(t.get("docNo").asText()).startsWith("OUT");
        assertThat(getJson("/api/v1/stock/documents?projectNo=" + project, tokenFor(Role.TEACHER), 200).get("data").get("total").asLong()).isEqualTo(2);
        assertThat(getJson("/api/v1/stock/documents?projectNo=" + project + "&mine=true", tokenFor(Role.TEACHER), 200).get("data").get("total").asLong()).isZero();

        // GUEST 无权查单据
        getJson("/api/v1/stock/documents", tokenFor(Role.GUEST), 403);
    }

    @Test
    void batchesPageAndTransactions() throws Exception {
        Long item = newItem("1");
        Long b = seedBatch(item, "10", "1", LocalDate.now().plusDays(3));
        seedBatch(item, "10", "1", null);
        LoginUser s = newUser(Role.STUDENT, null);
        postJson("/api/v1/stock/outbound", bearer(s), outReq(newProject(null), line(item, b, 2)), 200);
        JsonNode page = getJson("/api/v1/batches?itemId=" + item + "&expireBefore=" + LocalDate.now().plusDays(10), tokenFor(Role.GUEST), 200).get("data");
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("records").get(0).get("quantity").decimalValue()).isEqualByComparingTo("8");
        assertThat(getJson("/api/v1/batches?itemId=" + item + "&status=ACTIVE&page=1&size=1", tokenFor(Role.GUEST), 200)
                .get("data").get("records")).hasSize(1);
        assertThat(getJson("/api/v1/batches/" + b, tokenFor(Role.GUEST), 200).get("data").get("itemName").asText()).isNotBlank();
        JsonNode txns = getJson("/api/v1/batches/" + b + "/transactions", tokenFor(Role.LAB_ADMIN), 200).get("data");
        assertThat(txns).hasSize(1);
        assertThat(txns.get(0).get("balanceAfter").decimalValue()).isEqualByComparingTo("8");
        assertThat(getJson("/api/v1/batches/" + b + "/transactions", tokenFor(Role.STUDENT), 200).get("data")).isEmpty();
        assertThat(getJson("/api/v1/batches/" + b + "/transactions", bearer(s), 200).get("data")).hasSize(1);
    }
}
