package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 盘点明细 (stocktake_line) */
@Data
@TableName("stocktake_line")
public class StocktakeLine {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long stocktakeId;
    private Long batchId;
    private Long itemId;
    private BigDecimal bookQty;
    private BigDecimal actualQty;
    private BigDecimal diffQty;
    private Long checkedBy;
    private OffsetDateTime checkedAt;
    private String remark;
}
