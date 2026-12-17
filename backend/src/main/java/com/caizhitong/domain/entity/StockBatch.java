package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.Data;

/** 库存批次 (stock_batch) */
@Data
@TableName("stock_batch")
public class StockBatch {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long itemId;
    private String batchCode;
    /** 二维码内容 */
    private String barcode;
    private BigDecimal quantity;
    private BigDecimal initialQuantity;
    private BigDecimal unitPrice;
    private LocalDate productionDate;
    private LocalDate expireDate;
    private String location;
    private Long supplierId;
    /** ACTIVE/DEPLETED/EXPIRED/SCRAPPED */
    private String status;
    private Long inboundDocId;
    /** 乐观锁版本 */
    @Version
    private Integer version;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
