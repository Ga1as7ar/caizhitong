package com.caizhitong.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 材料视图(跨模块共享, 字段与 docs/API.md §4 ItemVO 一致)。 */
@Data
public class ItemVO {
    private Long id;
    private Long categoryId;
    private String categoryName;
    /** 类目路径名称, 如 "化学试剂/有机溶剂" */
    private String categoryPath;
    private String code;
    private String name;
    private String brand;
    private String model;
    private String spec;
    private String unit;
    private BigDecimal unitPrice;
    /** 生效安全库存(材料自身值, 为空则继承类目) */
    private BigDecimal safeStock;
    private BigDecimal totalStock;
    private Boolean lowStock;
    private String location;
    private Long supplierId;
    private String supplierName;
    private Long imageFileId;
    private Long manualFileId;
    private Boolean hazardous;
    private Boolean enabled;
    private JsonNode ext;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
