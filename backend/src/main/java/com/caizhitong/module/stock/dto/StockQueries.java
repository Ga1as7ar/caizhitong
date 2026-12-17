package com.caizhitong.module.stock.dto;

import com.caizhitong.common.api.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 库存模块查询参数(?page=&size= 由 PageQuery 提供)。from/to 支持 yyyy-MM-dd 或 ISO-8601 带时区时间。 */
public final class StockQueries {
    private StockQueries() {
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class DocQuery extends PageQuery {
        private String docType;
        private String status;
        private Long applicantId;
        private String projectNo;
        private String from;
        private String to;
        private String keyword;
        private Boolean mine;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class TxnQuery extends PageQuery {
        private String txnType;
        private Long itemId;
        private Long userId;
        private String projectNo;
        private String semesterCode;
        private String from;
        private String to;
        private Boolean mine;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class KeywordQuery extends PageQuery {
        private String keyword;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class BatchQuery extends PageQuery {
        private Long itemId;
        private String status;
        private String keyword;
        private LocalDate expireBefore;
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class StatusQuery extends PageQuery {
        private String status;
    }
}
