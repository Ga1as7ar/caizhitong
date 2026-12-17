package com.caizhitong.module.purchase;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** §21 采购计划请求/响应。 */
public final class PurchaseDtos {
    private PurchaseDtos() {
    }

    public record LineReq(@NotNull Long itemId, @NotNull @DecimalMin(value = "0.001") BigDecimal qty,
                          @NotNull @DecimalMin("0") BigDecimal estPrice, @Size(max = 256) String remark, Long alertId) {
    }

    public record PlanReq(@NotBlank @Size(max = 128) String title, Long supplierId, @Size(max = 512) String remark,
                          @NotEmpty @Size(max = 500) List<@Valid LineReq> lines) {
    }

    public record FromAlertsReq(@NotEmpty @Size(max = 500) List<Long> alertIds, @Size(max = 128) String title) {
    }

    public record StatusReq(@NotBlank String status) {
    }

    public record ContractReq(@NotNull Long fileId) {
    }

    public record LineVO(Long id, Long itemId, String itemCode, String itemName, String spec, String unit,
                         BigDecimal currentStock, BigDecimal safeStock, Long alertId, BigDecimal qty,
                         BigDecimal estPrice, BigDecimal amount, String remark) {
    }

    public record PlanVO(Long id, String planNo, String title, String status, Long creatorId, String creatorName,
                         Long approverId, String approverName, Long supplierId, String supplierName,
                         BigDecimal totalAmount, Long contractFileId, String remark, OffsetDateTime createdAt,
                         OffsetDateTime updatedAt) {
    }

    public record PlanDetailVO(Long id, String planNo, String title, String status, Long creatorId, String creatorName,
                               Long approverId, String approverName, Long supplierId, String supplierName,
                               BigDecimal totalAmount, Long contractFileId, String remark, OffsetDateTime createdAt,
                               OffsetDateTime updatedAt, List<LineVO> lines) {
        static PlanDetailVO of(PlanVO p, List<LineVO> lines) {
            return new PlanDetailVO(p.id(), p.planNo(), p.title(), p.status(), p.creatorId(), p.creatorName(),
                    p.approverId(), p.approverName(), p.supplierId(), p.supplierName(), p.totalAmount(),
                    p.contractFileId(), p.remark(), p.createdAt(), p.updatedAt(), lines);
        }
    }
}
