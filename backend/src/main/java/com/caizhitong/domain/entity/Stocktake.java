package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.OffsetDateTime;
import lombok.Data;

/** 盘点单 (stocktake) */
@Data
@TableName("stocktake")
public class Stocktake {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String stocktakeNo;
    private String title;
    /** IN_PROGRESS/COMPLETED/CANCELLED */
    private String status;
    private Long categoryId;
    private Long creatorId;
    private Long adjustDocId;
    private String remark;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    private OffsetDateTime finishedAt;
}
