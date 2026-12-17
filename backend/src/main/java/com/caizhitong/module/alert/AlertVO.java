package com.caizhitong.module.alert;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** §20 AlertVO。 */
public record AlertVO(Long id, Long itemId, String itemCode, String itemName, String unit, Long batchId, String batchCode,
                      String alertType, BigDecimal currentQty, BigDecimal threshold, String status, String message,
                      OffsetDateTime notifiedAt, String notifyChannels, String handledByName, OffsetDateTime createdAt,
                      OffsetDateTime resolvedAt) {
}
