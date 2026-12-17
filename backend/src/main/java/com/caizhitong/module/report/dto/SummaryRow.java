package com.caizhitong.module.report.dto;

import java.math.BigDecimal;

/** 学期耗材汇总行(§18 SummaryRow)。净耗 = 领用 − 归还(报废单列, 不计入课程净耗)。 */
public record SummaryRow(String categoryName, String itemCode, String itemName, String spec, String unit,
                         BigDecimal outQty, BigDecimal returnQty, BigDecimal scrapQty, BigDecimal netQty,
                         BigDecimal outAmount, BigDecimal returnAmount, BigDecimal netAmount) {
}
