package com.caizhitong.module.stock.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 归还请求(docs/API.md §12 ReturnReq)。 */
@Data
public class ReturnReq {
    @Size(max = 512)
    private String remark;
    /** 拍照说明 fileId */
    private List<Long> attachments;
    @NotEmpty
    @Size(max = 200)
    @Valid
    private List<Line> lines = new ArrayList<>();

    @Data
    public static class Line {
        @NotNull
        private Long outTxnId;
        @NotNull
        @Positive
        private BigDecimal qty;
        @Size(max = 512)
        private String remark;
    }
}
