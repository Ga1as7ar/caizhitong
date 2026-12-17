package com.caizhitong.module.report.dto;

import java.math.BigDecimal;

/**
 * 经费对应表汇总行(§18 FundRow)。netAmount = outAmount − returnAmount;
 * budgetUsedRate = netAmount / budgetAmount(比例值, 4 位小数, 如 0.1234 表示 12.34%)。
 */
public record FundRow(String projectNo, String projectName, String projectType, String fundCode, String ownerName,
                      String courseCode, long txnCount, BigDecimal outAmount, BigDecimal returnAmount,
                      BigDecimal netAmount, BigDecimal budgetAmount, BigDecimal budgetUsedRate) {
}
