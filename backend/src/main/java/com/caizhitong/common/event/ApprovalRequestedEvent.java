package com.caizhitong.common.event;

/**
 * 大额领用待审批事件: 通知模块据此给项目负责教师(无则全部 TEACHER/ADMIN)发站内信+邮件。
 *
 * @param approverId 指定审批人(项目 owner), 可为 null
 */
public record ApprovalRequestedEvent(Long docId, String docNo, Long applicantId, Long approverId,
                                     java.math.BigDecimal totalAmount) {
}
