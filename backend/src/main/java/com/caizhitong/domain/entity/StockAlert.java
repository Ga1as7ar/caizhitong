package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 库存预警 (stock_alert) */
@Data
@TableName("stock_alert")
public class StockAlert {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long itemId;
    private Long batchId;
    /** LOW_STOCK/EXPIRING/EXPIRED */
    private String alertType;
    private BigDecimal currentQty;
    private BigDecimal threshold;
    /** OPEN/ACKED/RESOLVED */
    private String status;
    private String message;
    private OffsetDateTime notifiedAt;
    private String notifyChannels;
    private Long handledBy;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    private OffsetDateTime resolvedAt;
}
