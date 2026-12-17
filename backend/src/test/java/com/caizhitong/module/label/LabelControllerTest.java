package com.caizhitong.module.label;

import com.caizhitong.module.support.Fixtures;
import com.caizhitong.module.support.PdfTestUtils;
import com.caizhitong.security.Role;
import com.caizhitong.module.support.ModuleTestBase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LabelControllerTest extends ModuleTestBase {

    private List<Long> batches(Fixtures f, int n) {
        Long cat = f.category(null, "标签类", BigDecimal.TEN);
        Long item = f.item(cat, "乙醇", "500ml AR", "12.50", null, "100");
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) ids.add(f.batch(item, "4", "12.50", LocalDate.of(2027, 6, 30)));
        return ids;
    }

    @Test
    void a4_3x8_25LabelsIsTwoPages() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        List<Long> ids = batches(f, 25);
        byte[] pdf = mvc.perform(get("/api/v1/labels/batches.pdf")
                        .param("ids", ids.stream().map(String::valueOf).collect(Collectors.joining(",")))
                        .header("Authorization", tokenFor(Role.LAB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf;charset=UTF-8"))
                .andReturn().getResponse().getContentAsByteArray();
        PdfTestUtils.Parsed p = PdfTestUtils.parse(pdf);
        assertThat(p.pages()).isEqualTo(2);
        assertThat(p.text()).contains("乙醇").contains("2027-06-30").contains("A-01-01");
        // 子集嵌入: 25 枚标签的 PDF 应远小于 24MB 字体文件
        assertThat(pdf.length).isLessThan(2_000_000);
    }

    @Test
    void otherLayouts() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        String ids = batches(f, 11).stream().map(String::valueOf).collect(Collectors.joining(","));
        byte[] big = mvc.perform(get("/api/v1/labels/batches.pdf").param("ids", ids).param("layout", "A4_2x5")
                .header("Authorization", tokenFor(Role.LAB_ADMIN))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(big).pages()).isEqualTo(2);
        byte[] thermal = mvc.perform(get("/api/v1/labels/batches.pdf").param("ids", ids).param("layout", "THERMAL_50x30")
                .header("Authorization", tokenFor(Role.LAB_ADMIN))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(thermal).pages()).isEqualTo(11);
    }

    @Test
    void studentCannotPrintButGuestCanGetPng() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        Long id = batches(f, 1).getFirst();
        mvc.perform(get("/api/v1/labels/batches.pdf").param("ids", String.valueOf(id))
                .header("Authorization", tokenFor(Role.STUDENT))).andExpect(status().isForbidden());
        byte[] png = mvc.perform(get("/api/v1/labels/batch/" + id + ".png").header("Authorization", tokenFor(Role.GUEST)))
                .andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(png[1]).isEqualTo((byte) 'P');
    }

    @Test
    void inboundLabels() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        List<Long> ids = batches(f, 3);
        Long doc = f.doc("IN", userIdOf(Role.LAB_ADMIN), null, null, null);
        for (Long b : ids) f.txn(doc, b, "IN", "4", "12.50", userIdOf(Role.LAB_ADMIN), null, null, null);
        byte[] pdf = mvc.perform(get("/api/v1/labels/inbound/" + doc + ".pdf").header("Authorization", tokenFor(Role.LAB_ADMIN)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfTestUtils.parse(pdf).pages()).isEqualTo(1);
    }
}
