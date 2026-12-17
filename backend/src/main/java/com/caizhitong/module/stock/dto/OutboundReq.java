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

/** 领用请求(docs/API.md §10 OutboundReq)。 */
@Data
public class OutboundReq {
    @NotBlank
    @Size(max = 32)
    private String projectNo;
    @NotBlank
    @Size(max = 256)
    private String usage;
    @Size(max = 32)
    private String courseCode;
    /** 缺省取当前学期 */
    @Size(max = 16)
    private String semesterCode;
    @Size(max = 512)
    private String remark;
    /** MANUAL / SCAN */
    private String source;
    @NotEmpty
    @Size(max = 200)
    @Valid
    private List<Line> lines = new ArrayList<>();

    @Data
    public static class Line {
        @NotNull
        private Long itemId;
        /** 为空则按 FEFO 自动分配(可能拆成多个批次事务) */
        private Long batchId;
        @NotNull
        @Positive
        private BigDecimal qty;
    }
}
