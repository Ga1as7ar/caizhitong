package com.caizhitong.module.stock;

import com.caizhitong.common.event.ApprovalDecidedEvent;
import com.caizhitong.common.event.ApprovalRequestedEvent;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** 大额领用审批: 待审批不扣库存 → 通过后扣减 / 驳回 / 撤回 / 权限。 */
@Import(ApprovalTest.Events.class)
class ApprovalTest extends StockTestBase {

    @TestConfiguration
    static class Events {
        static final List<Object> RECEIVED = new CopyOnWriteArrayList<>();

        @EventListener
        void on(ApprovalRequestedEvent e) {
            RECEIVED.add(e);
        }

        @EventListener
        void on(ApprovalDecidedEvent e) {
            RECEIVED.add(e);
        }
    }

    @Autowired
    Events events;

    @Test
    void bigAmountGoesPendingThenApprovedDeducts() throws Exception {
        Long item = newItem("100");
        Long b = seedBatch(item, "20", "100", null);
        LoginUser owner = newUser(Role.TEACHER, null);
        LoginUser other = newUser(Role.TEACHER, null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("5000"));
        String project = newProject(owner.id());

        JsonNode check = postJson("/api/v1/stock/outbound/check", bearer(student), outReq(project, line(item, 6)), 200).get("data");
        assertThat(check.get("needApproval").asBoolean()).isTrue();

        JsonNode d = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 6)), 200).get("data");
        long docId = d.get("id").asLong();
        assertThat(d.get("status").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(d.get("lines")).isEmpty();
        assertThat(d.get("pendingLines")).hasSize(1);
        assertThat(d.get("pendingLines").get(0).get("amount").decimalValue()).isEqualByComparingTo("600");
        assertThat(d.get("totalAmount").decimalValue()).isEqualByComparingTo("600");
        assertThat(batchQty(b)).isEqualByComparingTo("20");
        assertThat(Events.RECEIVED).anySatisfy(o -> {
            assertThat(o).isInstanceOf(ApprovalRequestedEvent.class);
            ApprovalRequestedEvent e = (ApprovalRequestedEvent) o;
            assertThat(e.docId()).isEqualTo(docId);
            assertThat(e.approverId()).isEqualTo(owner.id());
        });

        // 审批列表: 负责教师可见, 其他教师不可见, ADMIN 可见
        assertThat(ids(getJson("/api/v1/stock/approvals", bearer(owner), 200))).contains(docId);
        assertThat(ids(getJson("/api/v1/stock/approvals?size=500", bearer(other), 200))).doesNotContain(docId);
        assertThat(ids(getJson("/api/v1/stock/approvals?size=500", tokenFor(Role.ADMIN), 200))).contains(docId);
        // 学生不能审批; 非负责教师 403
        postJson("/api/v1/stock/approvals/" + docId + "/approve", bearer(student), Map.of(), 403);
        postJson("/api/v1/stock/approvals/" + docId + "/approve", bearer(other), Map.of(), 403);

        JsonNode ok = postJson("/api/v1/stock/approvals/" + docId + "/approve", bearer(owner), Map.of("comment", "同意"), 200).get("data");
        assertThat(ok.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(ok.get("approverId").asLong()).isEqualTo(owner.id());
        assertThat(ok.get("approverName").asText()).isEqualTo(owner.name());
        assertThat(ok.get("approveComment").asText()).isEqualTo("同意");
        assertThat(ok.get("lines")).hasSize(1);
        assertThat(ok.get("lines").get(0).get("userId").asLong()).isEqualTo(student.id());
        assertThat(ok.has("pendingLines")).isFalse();
        assertThat(batchQty(b)).isEqualByComparingTo("14");
        assertReconciled(item);
        assertThat(Events.RECEIVED).anySatisfy(o -> assertThat(o).isEqualTo(new ApprovalDecidedEvent(docId, ok.get("docNo").asText(), student.id(), true, "同意")));

        // 重复审批 4005
        assertThat(postJson("/api/v1/stock/approvals/" + docId + "/approve", bearer(owner), Map.of(), 409).get("code").asInt()).isEqualTo(4005);
    }

    @Test
    void approveWithInsufficientStockKeepsPending() throws Exception {
        Long item = newItem("100");
        Long b = seedBatch(item, "10", "100", null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("5000"));
        String project = newProject(null); // 无负责人项目: 任意 TEACHER 可审批
        long docId = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 8)), 200).get("data").get("id").asLong();
        // 期间库存被领走
        LoginUser lab = newUser(Role.LAB_ADMIN, null);
        postJson("/api/v1/stock/outbound", bearer(lab), outReq(project, line(item, 5)), 200);
        JsonNode e = postJson("/api/v1/stock/approvals/" + docId + "/approve", tokenFor(Role.TEACHER), Map.of(), 409);
        assertThat(e.get("code").asInt()).isEqualTo(4001);
        assertThat(jdbc.queryForObject("SELECT status FROM stock_document WHERE id = ?", String.class, docId)).isEqualTo("PENDING_APPROVAL");
        assertThat(batchQty(b)).isEqualByComparingTo("5");
        assertReconciled(item);
    }

    @Test
    void rejectAndCancel() throws Exception {
        Long item = newItem("100");
        Long b = seedBatch(item, "20", "100", null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("50000"));
        String project = newProject(null);
        long d1 = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 6)), 200).get("data").get("id").asLong();
        // 驳回必须带意见
        postJson("/api/v1/stock/approvals/" + d1 + "/reject", tokenFor(Role.TEACHER), Map.of(), 400);
        JsonNode r = postJson("/api/v1/stock/approvals/" + d1 + "/reject", tokenFor(Role.TEACHER), Map.of("comment", "用量过大"), 200).get("data");
        assertThat(r.get("status").asText()).isEqualTo("REJECTED");
        assertThat(r.get("approveComment").asText()).isEqualTo("用量过大");
        assertThat(batchQty(b)).isEqualByComparingTo("20");

        long d2 = postJson("/api/v1/stock/outbound", bearer(student), outReq(project, line(item, 7)), 200).get("data").get("id").asLong();
        LoginUser other = newUser(Role.STUDENT, null);
        postJson("/api/v1/stock/documents/" + d2 + "/cancel", bearer(other), Map.of(), 404);
        assertThat(postJson("/api/v1/stock/documents/" + d2 + "/cancel", bearer(student), Map.of(), 200).get("data").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(postJson("/api/v1/stock/approvals/" + d2 + "/approve", tokenFor(Role.ADMIN), Map.of(), 409).get("code").asInt()).isEqualTo(4005);
        assertThat(batchQty(b)).isEqualByComparingTo("20");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_transaction WHERE item_id = ?", Long.class, item)).isZero();
    }

    private static List<Long> ids(JsonNode page) {
        List<Long> out = new java.util.ArrayList<>();
        page.get("data").get("records").forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }
}
