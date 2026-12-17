package com.caizhitong.common.event;

/** 审批结果事件: 通知申请人。approved=false 表示驳回。 */
public record ApprovalDecidedEvent(Long docId, String docNo, Long applicantId, boolean approved, String comment) {
}
