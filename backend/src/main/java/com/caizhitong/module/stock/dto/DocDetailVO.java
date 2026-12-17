package com.caizhitong.module.stock.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.util.List;

/** 单据详情 = DocVO + 事务明细; 待审批单据额外给出 pendingLines(申请明细, 尚未扣库存)。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DocDetailVO extends DocVO {
    private List<TxnVO> lines;
    private List<PendingLine> pendingLines;
    /** 内部: 待审批 payload 原文, 不输出 */
    @JsonIgnore
    private JsonNode payload;

    @Data
    public static class PendingLine {
        private Long itemId;
        private String itemName;
        private Long batchId;
        private BigDecimal qty;
        private BigDecimal unitPrice;
        private BigDecimal amount;
    }
}
