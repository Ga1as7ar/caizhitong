package com.caizhitong.module.report.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 明细行(经费明细/个人明细共用)。RETURN 的数量与金额以负数表示, 明细合计即净额, 便于与汇总核对。 */
public record TxnLine(String projectNo, String fundCode, OffsetDateTime time, String docNo, String userName,
                      String itemCode, String itemName, String spec, String unit, String txnType,
                      BigDecimal qty, BigDecimal unitPrice, BigDecimal amount, String usage, BigDecimal returnedQty) {
}
