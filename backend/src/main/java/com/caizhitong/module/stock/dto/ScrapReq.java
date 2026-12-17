package com.caizhitong.module.stock.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 报废请求(docs/API.md §13 ScrapReq)。 */
@Data
public class ScrapReq {
    @NotBlank
    @Size(max = 256)
    private String reason;
    private List<Long> attachments;
    @NotEmpty
    @Size(max = 200)
    @Valid
    private List<Line> lines = new ArrayList<>();

    @Data
    public static class Line {
        @NotNull
        private Long batchId;
        @NotNull
        @Positive
        private BigDecimal qty;
        @Size(max = 512)
        private String remark;
    }
}
