package com.caizhitong.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 批次视图(跨模块共享, 字段与 docs/API.md §8 BatchVO 一致)。 */
@Data
public class BatchVO {
    private Long id;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private String unit;
    private String batchCode;
    private String barcode;
    private BigDecimal quantity;
    private BigDecimal initialQuantity;
    private BigDecimal unitPrice;
    private LocalDate productionDate;
    private LocalDate expireDate;
    private String location;
    private Long supplierId;
    private String supplierName;
    private String status;
    private OffsetDateTime createdAt;
}
