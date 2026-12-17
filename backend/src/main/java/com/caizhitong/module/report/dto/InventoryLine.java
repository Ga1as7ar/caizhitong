package com.caizhitong.module.report.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 库存台账行: 每个 ACTIVE 批次一行; 无可用批次的材料也输出一行(批次字段为空)。 */
public record InventoryLine(String categoryName, String itemCode, String itemName, String spec, String unit,
                            String batchCode, String location, LocalDate expireDate, BigDecimal quantity,
                            BigDecimal unitPrice, BigDecimal amount, BigDecimal totalStock, BigDecimal safeStock,
                            String flag) {
}
