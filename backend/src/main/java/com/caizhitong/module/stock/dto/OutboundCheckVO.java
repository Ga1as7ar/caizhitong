package com.caizhitong.module.stock.dto;

import java.math.BigDecimal;
import java.util.List;

/** 领用预检结果(不落库)。monthlyQuota 仅对学生有意义, 非学生为 null(不输出)。 */
public record OutboundCheckVO(boolean ok, boolean needApproval, BigDecimal totalAmount, BigDecimal monthUsedAmount,
                              BigDecimal monthlyQuota, List<Problem> problems) {
    public record Problem(Long itemId, String itemName, String message) {
    }
}
