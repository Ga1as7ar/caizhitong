package com.caizhitong.module.stock.support;

/** 库存模块常量(取值与 V1__init_schema.sql 的 CHECK 约束一致)。 */
public final class StockConst {
    private StockConst() {
    }

    public static final String TXN_IN = "IN";
    public static final String TXN_OUT = "OUT";
    public static final String TXN_RETURN = "RETURN";
    public static final String TXN_SCRAP = "SCRAP";
    public static final String TXN_ADJUST = "ADJUST";

    public static final String DOC_PENDING = "PENDING_APPROVAL";
    public static final String DOC_COMPLETED = "COMPLETED";
    public static final String DOC_REJECTED = "REJECTED";
    public static final String DOC_CANCELLED = "CANCELLED";

    public static final String BATCH_ACTIVE = "ACTIVE";
    public static final String BATCH_DEPLETED = "DEPLETED";
    public static final String BATCH_EXPIRED = "EXPIRED";
    public static final String BATCH_SCRAPPED = "SCRAPPED";

    public static final String ST_IN_PROGRESS = "IN_PROGRESS";
    public static final String ST_COMPLETED = "COMPLETED";
    public static final String ST_CANCELLED = "CANCELLED";

    public static final String SOURCE_MANUAL = "MANUAL";
    public static final String SOURCE_SCAN = "SCAN";
    public static final String SOURCE_IMPORT = "IMPORT";

    /** 单号前缀(DocNoGenerator) */
    public static String docPrefix(String docType) {
        return switch (docType) {
            case TXN_IN -> "IN";
            case TXN_OUT -> "OUT";
            case TXN_RETURN -> "RET";
            case TXN_SCRAP -> "SCR";
            case TXN_ADJUST -> "ADJ";
            default -> throw new IllegalArgumentException(docType);
        };
    }
}
