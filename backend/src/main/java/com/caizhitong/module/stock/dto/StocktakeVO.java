package com.caizhitong.module.stock.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 盘点单视图(docs/API.md §15)。 */
@Data
public class StocktakeVO {
    private Long id;
    private String stocktakeNo;
    private String title;
    private String status;
    private Long categoryId;
    private String categoryName;
    private String creatorName;
    private Integer totalLines;
    private Integer checkedLines;
    private Integer diffLines;
    private Long adjustDocId;
    private String remark;
    private OffsetDateTime createdAt;
    private OffsetDateTime finishedAt;
}
