package com.caizhitong.module.report;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.module.support.Fixtures;
import com.caizhitong.module.support.PdfTestUtils;
import com.caizhitong.security.Role;
import com.caizhitong.module.support.ModuleTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 报表金额正确性: 构造 OUT/RETURN/SCRAP 数据, 断言汇总值与手工计算精确相等(0 误差)。
 * <pre>
 * 材料 A 单价 12.35: OUT 3 + OUT 2.5(=67.93 拆分: 37.05 + 30.88), RETURN 1(12.35) → 净 4.5 / 55.58
 * 材料 B 单价 0.333: 实际批次单价 0.33(金额两位): OUT 7(2.31), RETURN 2(0.66), SCRAP 1(0.33) → 净 5 / 1.65
 * 其他学期 / 其他课程的数据不应计入。
 * </pre>
 */
class ReportTest extends ModuleTestBase {
    @Autowired
    ObjectMapper om;

    Fixtures f;
    String sem;
    String projA;
    String projB;
    Long catRoot;

    @BeforeEach
    void setUp() {
        f = new Fixtures(jdbc);
        sem = f.uniq("S").substring(0, Math.min(16, f.uniq("S").length()));
        projA = f.uniq("PA");
        projB = f.uniq("PB");
        Long teacher = f.user("TEACHER", "王老师");
        f.project(projA, "有机化学实验", "TEACHING", "FUND-001", teacher, "1000.00");
        f.project(projB, "纳米材料课题", "RESEARCH", "FUND-002", null, null);
        Long student = userIdOf(Role.STUDENT);
        catRoot = f.category(null, "化学试剂", null);
        Long sub = f.category(catRoot, "有机溶剂", null);
        Long cat2 = f.category(null, "玻璃器皿", null);
        Long itemA = f.item(sub, "乙醇", "500ml", "12.35", null, "100");
        Long itemB = f.item(cat2, "滴管", "3ml", "0.33", null, "100");
        Long bA = f.batch(itemA, "100", "12.35", LocalDate.of(2027, 1, 1));
        Long bB = f.batch(itemB, "100", "0.33", null);
        OffsetDateTime t = OffsetDateTime.of(2026, 10, 8, 10, 0, 0, 0, ZoneOffset.ofHours(8));

        Long out1 = f.doc("OUT", student, projA, sem, "实验");
        f.txn(out1, bA, "OUT", "3", "12.35", student, projA, sem, t);
        f.txn(out1, bA, "OUT", "2.5", "12.35", student, projA, sem, t);
        f.txn(out1, bB, "OUT", "7", "0.33", student, projB, sem, t);
        Long ret = f.doc("RETURN", student, projA, sem, "归还");
        f.txn(ret, bA, "RETURN", "1", "12.35", student, projA, sem, t.plusDays(1));
        f.txn(ret, bB, "RETURN", "2", "0.33", student, projB, sem, t.plusDays(1));
        Long scr = f.doc("SCRAP", userIdOf(Role.LAB_ADMIN), null, sem, null);
        f.txn(scr, bB, "SCRAP", "1", "0.33", userIdOf(Role.LAB_ADMIN), null, sem, t);
        // 干扰数据: 其他学期
        Long other = f.doc("OUT", student, projA, "OTHER-SEM", "x");
        f.txn(other, bA, "OUT", "10", "12.35", student, projA, "OTHER-SEM", t);
        // 干扰数据: 入库不计入
        Long in = f.doc("IN", userIdOf(Role.LAB_ADMIN), null, sem, null);
        f.txn(in, bA, "IN", "100", "12.35", userIdOf(Role.LAB_ADMIN), null, sem, t);
    }

    private JsonNode preview(String path, String... params) throws Exception {
        var req = get(path).header("Authorization", tokenFor(Role.TEACHER));
        for (int i = 0; i + 1 < params.length; i += 2) req.param(params[i], params[i + 1]);
        String body = mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return om.readTree(body).path("data");
    }

    @Test
    void semesterSummaryPreviewIsExact() throws Exception {
        JsonNode rows = preview("/api/v1/reports/preview/semester-summary", "semesterCode", sem);
        assertThat(rows.size()).isEqualTo(2);
        JsonNode a = find(rows, "itemName", f.p + "乙醇");
        assertThat(a.path("categoryName").asText()).isEqualTo(f.p + "化学试剂/" + f.p + "有机溶剂");
        assertThat(a.path("outQty").decimalValue()).isEqualByComparingTo("5.5");
        assertThat(a.path("returnQty").decimalValue()).isEqualByComparingTo("1");
        assertThat(a.path("netQty").decimalValue()).isEqualByComparingTo("4.5");
        // 37.05 + 30.88 = 67.93 (每笔先按两位小数入账再求和)
        assertThat(a.path("outAmount").decimalValue()).isEqualByComparingTo("67.93");
        assertThat(a.path("returnAmount").decimalValue()).isEqualByComparingTo("12.35");
        assertThat(a.path("netAmount").decimalValue()).isEqualByComparingTo("55.58");
        JsonNode b = find(rows, "itemName", f.p + "滴管");
        assertThat(b.path("outQty").decimalValue()).isEqualByComparingTo("7");
        assertThat(b.path("returnQty").decimalValue()).isEqualByComparingTo("2");
        assertThat(b.path("scrapQty").decimalValue()).isEqualByComparingTo("1");
        assertThat(b.path("netQty").decimalValue()).isEqualByComparingTo("5");
        assertThat(b.path("outAmount").decimalValue()).isEqualByComparingTo("2.31");
        assertThat(b.path("netAmount").decimalValue()).isEqualByComparingTo("1.65");

        // 按类目(含子树)过滤
        JsonNode onlyChem = preview("/api/v1/reports/preview/semester-summary", "semesterCode", sem, "categoryId", String.valueOf(catRoot));
        assertThat(onlyChem.size()).isEqualTo(1);
    }

    @Test
    void fundMappingPreviewIsExact() throws Exception {
        JsonNode rows = preview("/api/v1/reports/preview/fund-mapping", "semesterCode", sem);
        assertThat(rows.size()).isEqualTo(2);
        JsonNode a = find(rows, "projectNo", projA);
        assertThat(a.path("projectName").asText()).isEqualTo("有机化学实验");
        assertThat(a.path("fundCode").asText()).isEqualTo("FUND-001");
        assertThat(a.path("ownerName").asText()).isEqualTo("王老师");
        assertThat(a.path("projectType").asText()).isEqualTo("TEACHING");
        assertThat(a.path("txnCount").asLong()).isEqualTo(3);
        assertThat(a.path("outAmount").decimalValue()).isEqualByComparingTo("67.93");
        assertThat(a.path("returnAmount").decimalValue()).isEqualByComparingTo("12.35");
        assertThat(a.path("netAmount").decimalValue()).isEqualByComparingTo("55.58");
        assertThat(a.path("budgetAmount").decimalValue()).isEqualByComparingTo("1000");
        assertThat(a.path("budgetUsedRate").decimalValue()).isEqualByComparingTo("0.0556");
        JsonNode b = find(rows, "projectNo", projB);
        assertThat(b.path("netAmount").decimalValue()).isEqualByComparingTo("1.65");
        assertThat(b.has("budgetUsedRate")).isFalse();

        JsonNode one = preview("/api/v1/reports/preview/fund-mapping", "semesterCode", sem, "projectNo", projB);
        assertThat(one.size()).isEqualTo(1);
    }

    @Test
    void fundMappingXlsxReadBack() throws Exception {
        byte[] xlsx = mvc.perform(get("/api/v1/reports/fund-mapping").param("semesterCode", sem).param("format", "xlsx")
                        .header("Authorization", tokenFor(Role.TEACHER)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        // 汇总 sheet: 行 0 标题, 1 副标题, 2 表头, 3.. 数据, 最后一行合计
        List<Map<Integer, String>> s0 = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(s0.get(0).get(0)).contains("经费对应表");
        assertThat(s0.get(2).get(0)).isEqualTo("项目号");
        assertThat(s0).hasSize(3 + 2 + 1);
        Map<Integer, String> total = s0.getLast();
        assertThat(total.get(0)).isEqualTo("合计");
        assertThat(new BigDecimal(total.get(9))).isEqualByComparingTo("57.23"); // 55.58 + 1.65
        assertThat(new BigDecimal(total.get(6))).isEqualByComparingTo("5");
        assertThat(s0.toString()).doesNotContain("{.");
        // 明细 sheet: 5 笔 OUT/RETURN, 合计 = 汇总净额
        List<Map<Integer, String>> s1 = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(1).headRowNumber(0).doReadSync();
        assertThat(s1).hasSize(3 + 5 + 1);
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 3; i < s1.size() - 1; i++) sum = sum.add(new BigDecimal(s1.get(i).get(12)));
        assertThat(sum).isEqualByComparingTo("57.23");
        assertThat(new BigDecimal(s1.getLast().get(12))).isEqualByComparingTo("57.23");
    }

    @Test
    void semesterSummaryXlsxAndPdf() throws Exception {
        byte[] xlsx = mvc.perform(get("/api/v1/reports/semester-summary").param("semesterCode", sem)
                        .header("Authorization", tokenFor(Role.TEACHER)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Map<Integer, String>> s0 = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(s0).hasSize(3 + 2 + 1);
        assertThat(new BigDecimal(s0.getLast().get(11))).isEqualByComparingTo("57.23");
        assertThat(new BigDecimal(s0.getLast().get(9))).isEqualByComparingTo("70.24");

        byte[] pdf = mvc.perform(get("/api/v1/reports/semester-summary").param("semesterCode", sem).param("format", "pdf")
                        .header("Authorization", tokenFor(Role.TEACHER)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String text = PdfTestUtils.parse(pdf).text();
        assertThat(text).contains("学期耗材汇总表").contains("乙醇").contains("57.23").contains("70.24");

        byte[] fundPdf = mvc.perform(get("/api/v1/reports/fund-mapping").param("semesterCode", sem).param("format", "pdf")
                        .header("Authorization", tokenFor(Role.TEACHER)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(fundPdf).text()).contains("经费对应表").contains("领用明细").contains("FUND-001");
    }

    @Test
    void personalReportOnlySelfForStudent() throws Exception {
        // 使用独立学生账号, 避免与其他用例共享的 test_student 数据混在一起
        Long me = f.user("STUDENT", "小明");
        String myToken = "Bearer " + jwt.createAccessToken(new com.caizhitong.security.LoginUser(me, "xm", "小明", Role.STUDENT), 0);
        Long other = f.user("STUDENT", "其他同学");
        Long b = jdbc.queryForObject("SELECT id FROM stock_batch WHERE item_id = (SELECT id FROM material_item WHERE name = ?)", Long.class, f.p + "乙醇");
        OffsetDateTime t = OffsetDateTime.of(2026, 10, 9, 9, 0, 0, 0, ZoneOffset.ofHours(8));
        Long d = f.doc("OUT", me, projA, sem, "x");
        f.txn(d, b, "OUT", "3", "12.35", me, projA, sem, t);
        f.txn(d, b, "OUT", "0.5", "12.35", me, projA, sem, t);
        f.txn(d, b, "OUT", "9", "12.35", me, projA, sem, t.minusMonths(2)); // 时间范围外
        Long r = f.doc("RETURN", me, projA, sem, "x");
        f.txn(r, b, "RETURN", "1", "12.35", me, projA, sem, t.plusHours(1));
        Long d2 = f.doc("OUT", other, projA, sem, "x");
        f.txn(d2, b, "OUT", "1", "12.35", other, projA, sem, t);

        // 学生传 userId=别人 被忽略, 只导出本人
        byte[] xlsx = mvc.perform(get("/api/v1/reports/personal").param("userId", String.valueOf(other))
                        .param("from", "2026-10-01").param("to", "2026-10-31").header("Authorization", myToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Map<Integer, String>> rows = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(rows.get(0).get(0)).contains("小明");
        assertThat(rows).hasSize(3 + 3 + 1);
        // 37.05 + 6.18 − 12.35 = 30.88 (0.5 × 12.35 = 6.175 → 6.18)
        assertThat(num(rows.getLast().get(9))).isEqualByComparingTo("30.88");

        // 教师可指定 userId
        byte[] x2 = mvc.perform(get("/api/v1/reports/personal").param("userId", String.valueOf(other))
                        .header("Authorization", tokenFor(Role.TEACHER)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Map<Integer, String>> r2 = EasyExcel.read(new ByteArrayInputStream(x2)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(r2).hasSize(3 + 1 + 1);

        byte[] pdf = mvc.perform(get("/api/v1/reports/personal").param("format", "pdf").header("Authorization", myToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(pdf).text()).contains("个人领用明细").contains("小明");
        mvc.perform(get("/api/v1/reports/semester-summary").header("Authorization", myToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void inventoryReport() throws Exception {
        byte[] xlsx = mvc.perform(get("/api/v1/reports/inventory").param("categoryId", String.valueOf(catRoot))
                        .header("Authorization", tokenFor(Role.LAB_ADMIN)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        List<Map<Integer, String>> rows = EasyExcel.read(new ByteArrayInputStream(xlsx)).sheet(0).headRowNumber(0).doReadSync();
        assertThat(rows).hasSize(3 + 1 + 1);
        assertThat(num(rows.getLast().get(10))).isEqualByComparingTo("1235.00");
        byte[] pdf = mvc.perform(get("/api/v1/reports/inventory").param("format", "pdf")
                        .header("Authorization", tokenFor(Role.LAB_ADMIN)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(pdf).text()).contains("库存台账");
    }

    /** EasyExcel 按单元格格式读取(带千分位), 转回 BigDecimal。 */
    private static BigDecimal num(String s) {
        return new BigDecimal(s.replace(",", ""));
    }

    private static JsonNode find(JsonNode arr, String field, String value) {
        for (JsonNode n : arr) if (value.equals(n.path(field).asText())) return n;
        throw new AssertionError("未找到 " + field + "=" + value + " in " + arr);
    }
}
