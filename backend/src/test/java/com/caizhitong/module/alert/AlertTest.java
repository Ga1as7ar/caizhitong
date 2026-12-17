package com.caizhitong.module.alert;

import com.caizhitong.common.event.ApprovalDecidedEvent;
import com.caizhitong.common.event.StockChangedEvent;
import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.support.Fixtures;
import com.caizhitong.module.support.ModuleTestBase;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AlertTest extends ModuleTestBase {
    @Autowired
    AlertService alertService;
    @Autowired
    AlertNotifier notifier;
    @Autowired
    ApplicationEventPublisher publisher;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    SysConfigService sysConfig;
    @Autowired
    ObjectMapper om;

    Fixtures f;

    @BeforeEach
    void setUp() {
        f = new Fixtures(jdbc);
        reset(mailSender);
        // 先把历史未通知预警认领掉, 避免干扰本用例的通知断言
        notifier.notifyPending();
    }

    private Map<String, Object> openAlert(Long itemId, String type) {
        List<Map<String, Object>> l = jdbc.queryForList(
                "SELECT * FROM stock_alert WHERE item_id = ? AND alert_type = ? AND status <> 'RESOLVED'", itemId, type);
        return l.isEmpty() ? null : l.getFirst();
    }

    private int count(Long itemId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM stock_alert WHERE item_id = ? AND alert_type = ?", Integer.class, itemId, type);
    }

    @Test
    void lowStockCreateNoDuplicateAutoResolve() {
        Long cat = f.category(null, "安全库存类", new BigDecimal("10"));
        Long inherit = f.item(cat, "继承类目阈值", null, "1.00", null, "4");      // 生效 10, 低
        Long own = f.item(cat, "自身阈值", null, "1.00", "3", "4");               // 生效 3, 不低
        Long none = f.item(f.category(null, "无阈值类", null), "无阈值", null, "1.00", null, "0");

        AlertService.EvaluateResult r = alertService.evaluate(List.of(inherit, own, none));
        assertThat(r.created()).hasSize(1);
        Map<String, Object> a = openAlert(inherit, "LOW_STOCK");
        assertThat(a).isNotNull();
        assertThat((BigDecimal) a.get("threshold")).isEqualByComparingTo("10");
        assertThat((BigDecimal) a.get("current_qty")).isEqualByComparingTo("4");
        assertThat(openAlert(own, "LOW_STOCK")).isNull();
        assertThat(openAlert(none, "LOW_STOCK")).isNull();

        // 重复评估不重复产生; 数量变化会刷新 current_qty
        jdbc.update("UPDATE material_item SET total_stock = 2 WHERE id = ?", inherit);
        assertThat(alertService.evaluate(List.of(inherit)).created()).isEmpty();
        assertThat(alertService.evaluate(null).created()).doesNotContain(((Number) a.get("id")).longValue());
        assertThat(count(inherit, "LOW_STOCK")).isEqualTo(1);
        assertThat((BigDecimal) openAlert(inherit, "LOW_STOCK").get("current_qty")).isEqualByComparingTo("2");

        // ACKED 状态也算未关闭, 不重复
        jdbc.update("UPDATE stock_alert SET status = 'ACKED' WHERE id = ?", a.get("id"));
        alertService.evaluate(List.of(inherit));
        assertThat(count(inherit, "LOW_STOCK")).isEqualTo(1);

        // 补足库存后自动关闭
        jdbc.update("UPDATE material_item SET total_stock = 10 WHERE id = ?", inherit);
        assertThat(alertService.evaluate(List.of(inherit)).resolved()).isEqualTo(1);
        assertThat(openAlert(inherit, "LOW_STOCK")).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM stock_alert WHERE id = ?", String.class, a.get("id"))).isEqualTo("RESOLVED");

        // 再次跌破: 产生新的一条
        jdbc.update("UPDATE material_item SET total_stock = 1 WHERE id = ?", inherit);
        assertThat(alertService.evaluate(List.of(inherit)).created()).hasSize(1);
        assertThat(count(inherit, "LOW_STOCK")).isEqualTo(2);
    }

    @Test
    void expiringAndExpiredBatches() {
        sysConfig.set(SysConfigService.Keys.EXPIRE_WARN_DAYS, "30");
        Long cat = f.category(null, "有效期类", null);
        Long item = f.item(cat, "缓冲液", null, "5.00", null, "30");
        LocalDate today = LocalDate.now(AlertService.ZONE);
        Long soon = f.batch(item, "10", "5.00", today.plusDays(10));
        Long past = f.batch(item, "10", "5.00", today.minusDays(1));
        Long far = f.batch(item, "10", "5.00", today.plusDays(100));
        Long empty = f.batch(item, "0", "5.00", today.plusDays(5));

        alertService.evaluate(List.of(item));
        assertThat(jdbc.queryForList("SELECT batch_id FROM stock_alert WHERE item_id = ? AND alert_type = 'EXPIRING' AND status = 'OPEN'", Long.class, item))
                .containsExactly(soon);
        assertThat(jdbc.queryForList("SELECT batch_id FROM stock_alert WHERE item_id = ? AND alert_type = 'EXPIRED' AND status = 'OPEN'", Long.class, item))
                .containsExactly(past);
        assertThat(far).isNotNull();
        assertThat(empty).isNotNull();

        // 临期批次用完 → 自动关闭; 过期批次报废 → 自动关闭
        jdbc.update("UPDATE stock_batch SET quantity = 0, status = 'DEPLETED' WHERE id = ?", soon);
        jdbc.update("UPDATE stock_batch SET status = 'SCRAPPED' WHERE id = ?", past);
        alertService.evaluate(List.of(item));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_alert WHERE item_id = ? AND status <> 'RESOLVED'", Integer.class, item)).isZero();
    }

    @Test
    void stockChangedEventAfterCommitCreatesAlertAsyncAndNotifiesOnce() throws Exception {
        sysConfig.set(SysConfigService.Keys.ALERT_EMAIL_ENABLED, "true");
        // 第一次发送失败, 第二次成功 → 验证重试 1 次
        doThrow(new MailSendException("smtp down")).doNothing().when(mailSender).send(any(SimpleMailMessage.class));
        Long labAdmin = userIdOf(Role.LAB_ADMIN);
        Long cat = f.category(null, "事件类", new BigDecimal("5"));
        Long item = f.item(cat, "事件材料", null, "1.00", null, "100");

        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE material_item SET total_stock = 1 WHERE id = ?", item);
            publisher.publishEvent(new StockChangedEvent(List.of(item), "OUT", 1L));
            // 事务未提交前不应评估
            assertThat(openAlert(item, "LOW_STOCK")).isNull();
        });
        await(10000, () -> {
            Map<String, Object> a = openAlert(item, "LOW_STOCK");
            return a != null && a.get("notify_channels") != null;
        }, "异步产生预警并通知");
        Map<String, Object> a = openAlert(item, "LOW_STOCK");
        assertThat(a.get("notified_at")).isNotNull();
        assertThat((String) a.get("notify_channels")).contains("INAPP").contains("EMAIL");
        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sys_notification WHERE user_id = ? AND type = 'ALERT' AND content LIKE ?",
                Integer.class, labAdmin, "%" + f.p + "事件材料%")).isEqualTo(1);

        // 同一未关闭预警只通知一次
        reset(mailSender);
        tx.executeWithoutResult(s -> publisher.publishEvent(new StockChangedEvent(List.of(item), "OUT", 2L)));
        Thread.sleep(500);
        assertThat(notifier.notifyPending()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sys_notification WHERE user_id = ? AND type = 'ALERT' AND content LIKE ?",
                Integer.class, labAdmin, "%" + f.p + "事件材料%")).isEqualTo(1);
        verify(mailSender, times(0)).send(any(SimpleMailMessage.class));
    }

    @Test
    void emailDisabledBySysConfig() {
        sysConfig.set(SysConfigService.Keys.ALERT_EMAIL_ENABLED, "false");
        try {
            Long cat = f.category(null, "关邮件类", new BigDecimal("5"));
            Long item = f.item(cat, "关邮件材料", null, "1.00", null, "1");
            alertService.evaluate(List.of(item));
            assertThat(notifier.notifyPending()).isGreaterThanOrEqualTo(1);
            assertThat((String) openAlert(item, "LOW_STOCK").get("notify_channels")).isEqualTo("INAPP");
            verify(mailSender, times(0)).send(any(SimpleMailMessage.class));
        } finally {
            sysConfig.set(SysConfigService.Keys.ALERT_EMAIL_ENABLED, "true");
        }
    }

    @Test
    void alertApisAndNotifications() throws Exception {
        doNothing().when(mailSender).send(any(SimpleMailMessage.class));
        Long cat = f.category(null, "接口类", new BigDecimal("5"));
        Long item = f.item(cat, "接口材料", null, "1.00", null, "1");
        String lab = tokenFor(Role.LAB_ADMIN);
        String token = tokenFor(Role.PURCHASER); // 先确保采购员存在, 才能收到扫描后的异步通知
        mvc.perform(post("/api/v1/alerts/scan").header("Authorization", lab))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        Long alertId = ((Number) openAlert(item, "LOW_STOCK").get("id")).longValue();

        String body = mvc.perform(get("/api/v1/alerts").param("status", "OPEN").param("alertType", "LOW_STOCK").param("size", "500")
                .header("Authorization", tokenFor(Role.TEACHER))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode recs = om.readTree(body).path("data").path("records");
        boolean found = false;
        for (JsonNode n : recs) if (n.path("id").asLong() == alertId) {
            found = true;
            assertThat(n.path("itemName").asText()).isEqualTo(f.p + "接口材料");
            assertThat(n.path("threshold").decimalValue()).isEqualByComparingTo("5");
        }
        assertThat(found).isTrue();
        mvc.perform(get("/api/v1/alerts").header("Authorization", tokenFor(Role.STUDENT))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/alerts/" + alertId + "/ack").header("Authorization", tokenFor(Role.PURCHASER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACKED"))
                .andExpect(jsonPath("$.data.handledByName").value("测试采购员"));
        mvc.perform(post("/api/v1/alerts/" + alertId + "/resolve").header("Authorization", lab))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED"));
        mvc.perform(post("/api/v1/alerts/" + alertId + "/resolve").header("Authorization", lab)).andExpect(status().isConflict());

        // 站内通知(scan 后异步发送)
        await(5000, () -> jdbc.queryForObject("SELECT notify_channels FROM stock_alert WHERE id = ?", String.class, alertId) != null,
                "扫描后异步通知");
        long unread = om.readTree(mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", token))
                .andReturn().getResponse().getContentAsString()).path("data").path("count").asLong();
        assertThat(unread).isGreaterThan(0);
        JsonNode page = om.readTree(mvc.perform(get("/api/v1/notifications").param("unreadOnly", "true").header("Authorization", token))
                .andReturn().getResponse().getContentAsString()).path("data");
        long nid = page.path("records").get(0).path("id").asLong();
        mvc.perform(post("/api/v1/notifications/" + nid + "/read").header("Authorization", token)).andExpect(status().isOk());
        // 不能标记别人的通知
        mvc.perform(post("/api/v1/notifications/" + nid + "/read").header("Authorization", tokenFor(Role.STUDENT)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/notifications/read-all").header("Authorization", token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", token))
                .andExpect(jsonPath("$.data.count").value(0));
    }

    @Test
    void approvalDecidedNotifiesApplicant() throws Exception {
        Long applicant = f.user("STUDENT", "申请人");
        tx.executeWithoutResult(s -> publisher.publishEvent(new ApprovalDecidedEvent(9L, "OUT-X-1", applicant, false, "金额过大")));
        await(5000, () -> jdbc.queryForObject("SELECT count(*) FROM sys_notification WHERE user_id = ?", Integer.class, applicant) == 1,
                "审批结果通知");
        assertThat(jdbc.queryForObject("SELECT content FROM sys_notification WHERE user_id = ?", String.class, applicant))
                .contains("已驳回").contains("金额过大");
        verify(mailSender, atLeast(0)).send(any(SimpleMailMessage.class));
    }
}
