package com.caizhitong.common.event;

/**
 * 入库完成事件(AFTER_COMMIT 监听): 通知模块据此邮件/站内信通知管理员。
 */
public record InboundCompletedEvent(Long docId, String docNo, Long operatorId, int lineCount,
                                    java.math.BigDecimal totalAmount) {
}
