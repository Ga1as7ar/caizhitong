package com.caizhitong.module.stock.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 入库请求(docs/API.md §9 InboundReq)。 */
@Data
public class InboundReq {
    private Long supplierId;
    @Size(max = 512)
    private String remark;
    /** MANUAL / SCAN / IMPORT, 缺省 MANUAL */
    private String source;
    /** 合同/发票 fileId */
    private List<Long> attachments;
    @NotEmpty
    @Size(max = 2000)
    @Valid
    private List<Line> lines = new ArrayList<>();

    @Data
    public static class Line {
        @NotNull
        private Long itemId;
        @NotNull
        @Positive
        private BigDecimal qty;
        /** 缺省取材料单价 */
        @DecimalMin("0")
        private BigDecimal unitPrice;
        private LocalDate productionDate;
        private LocalDate expireDate;
        @Size(max = 64)
        private String location;
        /** 厂商原码, 为空时使用 CZT:B:&lt;batchCode&gt; */
        @Size(max = 256)
        private String barcode;
        /** 扩展(契约外, 可选): 行级供应商, 缺省取单据 supplierId; Excel 导入按"供应商名称"列解析填入 */
        private Long supplierId;
    }
}
