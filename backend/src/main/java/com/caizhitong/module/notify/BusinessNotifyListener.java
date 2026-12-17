package com.caizhitong.module.notify;

import com.caizhitong.common.event.ApprovalDecidedEvent;
import com.caizhitong.common.event.ApprovalRequestedEvent;
import com.caizhitong.common.event.InboundCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 业务事件通知(均在事务提交后异步执行, 失败只记日志)。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BusinessNotifyListener {
    private final NotificationService notifications;

    /** 入库完成: 通知实验员/采购员/管理员(不含操作人本人)。 */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onInbound(InboundCompletedEvent e) {
        List<Long> to = notifications.userIdsByRoles(List.of("LAB_ADMIN", "PURCHASER", "ADMIN")).stream()
                .filter(id -> !id.equals(e.operatorId())).toList();
        notifications.dispatch(new NotificationMessage("INBOUND", "入库完成: " + e.docNo(),
                "入库单 " + e.docNo() + " 已完成, 共 " + e.lineCount() + " 行, 金额 " + money(e.totalAmount()) + " 元。可打印批次标签。",
                null, "/stock/documents/" + e.docId(), to, null));
    }

    /** 大额领用待审批: 指定审批人, 否则全部教师。 */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onApprovalRequested(ApprovalRequestedEvent e) {
        List<Long> to = e.approverId() != null ? List.of(e.approverId()) : notifications.userIdsByRoles(List.of("TEACHER"));
        if (to.isEmpty()) to = notifications.userIdsByRoles(List.of("ADMIN"));
        notifications.dispatch(new NotificationMessage("APPROVAL", "待审批领用单: " + e.docNo(),
                "领用单 " + e.docNo() + " 金额 " + money(e.totalAmount()) + " 元, 超过审批阈值, 请及时审批。",
                null, "/stock/approvals", to, null));
    }

    /** 审批结果: 通知申请人。 */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onApprovalDecided(ApprovalDecidedEvent e) {
        String result = e.approved() ? "已通过" : "已驳回";
        notifications.dispatch(new NotificationMessage("APPROVAL", "领用单" + result + ": " + e.docNo(),
                "你的领用单 " + e.docNo() + " " + result
                        + (e.comment() != null && !e.comment().isBlank() ? ", 审批意见: " + e.comment() : "") + "。",
                null, "/stock/documents/" + e.docId(), List.of(e.applicantId()), null));
    }

    private static String money(BigDecimal v) {
        return v == null ? "0.00" : v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
