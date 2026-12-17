package com.caizhitong.module.report;

import com.caizhitong.module.support.Fixtures;
import com.caizhitong.module.support.PdfTestUtils;
import com.caizhitong.security.Role;
import com.caizhitong.module.support.ModuleTestBase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocumentPdfTest extends ModuleTestBase {

    @Test
    void outboundDocPdfWithChineseTitleAndOwnership() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        Long student = userIdOf(Role.STUDENT);
        Long cat = f.category(null, "化学试剂", null);
        Long item = f.item(cat, "丙酮", "500ml", "23.40", null, "10");
        Long b = f.batch(item, "10", "23.40", null);
        Long doc = f.doc("OUT", student, "PJ-DOC-1", "2026-2027-1", "有机合成实验");
        f.txn(doc, b, "OUT", "3", "23.40", student, "PJ-DOC-1", "2026-2027-1", null);
        f.txn(doc, b, "OUT", "1.5", "23.40", student, "PJ-DOC-1", "2026-2027-1", null);

        byte[] pdf = mvc.perform(get("/api/v1/documents/" + doc + "/pdf").header("Authorization", tokenFor(Role.STUDENT)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        PdfTestUtils.Parsed p = PdfTestUtils.parse(pdf);
        assertThat(p.text()).contains("领用单").contains("有机合成实验").contains("PJ-DOC-1")
                .contains("105.30").contains("壹佰零伍元叁角").contains("签字");
        assertThat(new BigDecimal("4.5").multiply(new BigDecimal("23.40"))).isEqualByComparingTo("105.30");

        // 其他学生不可下载
        Long other = f.user("STUDENT", "别人");
        Long doc2 = f.doc("OUT", other, "PJ-DOC-1", "2026-2027-1", "x");
        mvc.perform(get("/api/v1/documents/" + doc2 + "/pdf").header("Authorization", tokenFor(Role.STUDENT)))
                .andExpect(status().isForbidden());
        // 实验员可下载任意单据
        mvc.perform(get("/api/v1/documents/" + doc2 + "/pdf").header("Authorization", tokenFor(Role.LAB_ADMIN)))
                .andExpect(status().isOk());
    }

    @Test
    void otherDocTypes() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        Long admin = userIdOf(Role.LAB_ADMIN);
        Long cat = f.category(null, "耗材", null);
        Long item = f.item(cat, "移液枪头", "200μl", "0.35", null, "10");
        Long b = f.batch(item, "1000", "0.35", null);
        for (String[] t : new String[][]{{"IN", "入库单"}, {"SCRAP", "报废单"}, {"ADJUST", "盘点调整单"}, {"RETURN", "归还单"}}) {
            Long doc = f.doc(t[0], admin, null, null, null);
            f.txn(doc, b, t[0], "2", "0.35", admin, null, null, null);
            byte[] pdf = mvc.perform(get("/api/v1/documents/" + doc + "/pdf").header("Authorization", tokenFor(Role.LAB_ADMIN)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertThat(PdfTestUtils.parse(pdf).text()).contains(t[1]).contains("移液枪头");
        }
    }

    @Test
    void rmbUpper() {
        assertThat(com.caizhitong.module.report.pdf.PdfSupport.rmbUpper(new BigDecimal("1004.05"))).isEqualTo("壹仟零肆元零伍分");
        assertThat(com.caizhitong.module.report.pdf.PdfSupport.rmbUpper(new BigDecimal("100000"))).isEqualTo("壹拾万元整");
        assertThat(com.caizhitong.module.report.pdf.PdfSupport.rmbUpper(new BigDecimal("0.5"))).isEqualTo("零元伍角");
        assertThat(com.caizhitong.module.report.pdf.PdfSupport.rmbUpper(new BigDecimal("10010.10"))).isEqualTo("壹万零壹拾元壹角");
    }
}
