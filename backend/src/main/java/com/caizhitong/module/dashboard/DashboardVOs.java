package com.caizhitong.module.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** §19 仪表盘返回结构。 */
public final class DashboardVOs {
    private DashboardVOs() {
    }

    public record OverviewVO(long itemCount, long batchCount, BigDecimal totalStockAmount, long lowStockCount,
                             long expiringCount, long openAlertCount, long todayOutCount, long todayInCount,
                             BigDecimal monthOutAmount, long pendingApprovalCount) {
    }

    public record TrendPoint(LocalDate date, BigDecimal inQty, BigDecimal outQty, BigDecimal inAmount, BigDecimal outAmount) {
    }

    public record TopItem(Long itemId, String itemName, String unit, BigDecimal qty, BigDecimal amount) {
    }

    public record CategoryShare(Long categoryId, String categoryName, BigDecimal stockAmount, long itemCount) {
    }

    /** 最近记录(TxnVO 的子集字段)。 */
    public record RecentTxn(Long id, Long docId, String docNo, Long batchId, String batchCode, Long itemId, String itemCode,
                            String itemName, String unit, Long categoryId, String txnType, BigDecimal qty,
                            BigDecimal unitPrice, BigDecimal amount, BigDecimal balanceAfter, Long userId, String userName,
                            String projectNo, String courseCode, String semesterCode, String usage, Long refTxnId,
                            BigDecimal returnedQty, BigDecimal returnableQty, String remark, OffsetDateTime createTime) {
    }

    public record MyDashboard(BigDecimal monthUsedAmount, BigDecimal monthlyQuota, long pendingReturnCount,
                              List<RecentTxn> recent) {
    }
}
