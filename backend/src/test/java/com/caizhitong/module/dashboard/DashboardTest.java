package com.caizhitong.module.dashboard;

import com.caizhitong.module.support.Fixtures;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.caizhitong.module.support.ModuleTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardTest extends ModuleTestBase {
    @Autowired
    ObjectMapper om;
    @Autowired
    DashboardService service;

    private JsonNode call(String path, String token) throws Exception {
        return om.readTree(mvc.perform(get(path).header("Authorization", token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
    }

    @Test
    void overviewCachedAndCounts() throws Exception {
        String token = tokenFor(Role.STUDENT);
        service.evictAll();
        JsonNode before = call("/api/v1/dashboard/overview", token);
        Fixtures f = new Fixtures(jdbc);
        Long cat = f.category(null, "仪表类", java.math.BigDecimal.TEN);
        Long item = f.item(cat, "低库存物", null, "2.00", null, "3");
        f.batch(item, "3", "2.00", LocalDate.now().plusDays(3));
        // 缓存 30s 内不变
        JsonNode cached = call("/api/v1/dashboard/overview", token);
        assertThat(cached.path("itemCount").asLong()).isEqualTo(before.path("itemCount").asLong());
        service.evictAll();
        JsonNode after = call("/api/v1/dashboard/overview", token);
        assertThat(after.path("itemCount").asLong()).isEqualTo(before.path("itemCount").asLong() + 1);
        assertThat(after.path("lowStockCount").asLong()).isEqualTo(before.path("lowStockCount").asLong() + 1);
        assertThat(after.path("expiringCount").asLong()).isEqualTo(before.path("expiringCount").asLong() + 1);
        assertThat(after.path("totalStockAmount").decimalValue().subtract(before.path("totalStockAmount").decimalValue()))
                .isEqualByComparingTo("6.00");
    }

    @Test
    void trendFillsMissingDaysAndTopAndShareAndMy() throws Exception {
        Fixtures f = new Fixtures(jdbc);
        Long me = f.user("STUDENT", "看板同学");
        String token = "Bearer " + jwt.createAccessToken(new LoginUser(me, "kb", "看板同学", Role.STUDENT), 0);
        Long root = f.category(null, "大类A", null);
        Long sub = f.category(root, "子类A", null);
        Long item = f.item(sub, "试剂X", null, "10.00", null, "50");
        Long b = f.batch(item, "50", "10.00", null);
        Long d = f.doc("OUT", me, null, null, "x");
        f.txn(d, b, "OUT", "4", "10.00", me, null, null, OffsetDateTime.now().minusDays(2));
        Long r = f.doc("RETURN", me, null, null, "x");
        f.txn(r, b, "RETURN", "1", "10.00", me, null, null, OffsetDateTime.now().minusDays(2));
        service.evictAll();

        JsonNode trend = call("/api/v1/dashboard/trend?days=7", token);
        assertThat(trend.size()).isEqualTo(7);
        assertThat(trend.get(6).path("date").asText()).isEqualTo(LocalDate.now(DashboardService.ZONE).toString());
        assertThat(trend.get(4).path("outAmount").decimalValue()).isGreaterThanOrEqualTo(new java.math.BigDecimal("30"));

        JsonNode top = call("/api/v1/dashboard/top-items?days=7&limit=50", token);
        boolean found = false;
        for (JsonNode n : top) {
            if (n.path("itemId").asLong() == item) {
                found = true;
                assertThat(n.path("qty").decimalValue()).isEqualByComparingTo("3");
                assertThat(n.path("amount").decimalValue()).isEqualByComparingTo("30.00");
            }
        }
        assertThat(found).isTrue();

        JsonNode share = call("/api/v1/dashboard/category-share", token);
        JsonNode mine = null;
        for (JsonNode n : share) if (n.path("categoryId").asLong() == root) mine = n;
        assertThat(mine).isNotNull();
        assertThat(mine.path("stockAmount").decimalValue()).isEqualByComparingTo("500.00");
        assertThat(mine.path("itemCount").asLong()).isEqualTo(1);

        JsonNode my = call("/api/v1/dashboard/my", token);
        assertThat(my.path("monthlyQuota").decimalValue()).isEqualByComparingTo("2000");
        assertThat(my.path("recent").size()).isEqualTo(2);
        assertThat(my.path("pendingReturnCount").asLong()).isEqualTo(1);
    }
}
