package com.caizhitong.module.stock.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 盘点相关请求体。 */
public final class StocktakeReqs {
    private StocktakeReqs() {
    }

    /** POST /stocktakes */
    @Data
    public static class Create {
        @NotBlank
        @Size(max = 128)
        private String title;
        /** 盘点范围类目(含子树), 为空=全库 */
        private Long categoryId;
        @Size(max = 512)
        private String remark;
    }

    /** PUT /stocktakes/{id}/lines/{lineId} */
    @Data
    public static class LineUpdate {
        @NotNull
        @PositiveOrZero
        private BigDecimal actualQty;
        @Size(max = 256)
        private String remark;
    }

    /** POST /stocktakes/{id}/scan */
    @Data
    public static class Scan {
        @NotBlank
        @Size(max = 256)
        private String code;
        @NotNull
        @PositiveOrZero
        private BigDecimal actualQty;
    }
}
