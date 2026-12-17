package com.caizhitong.domain.vo;

/** 二维码内容约定(见 docs/API.md "扫码约定")。 */
public final class ScanCodes {
    public static final String BATCH_PREFIX = "CZT:B:";
    public static final String ITEM_PREFIX = "CZT:I:";

    private ScanCodes() {
    }

    public static String forBatch(String batchCode) {
        return BATCH_PREFIX + batchCode;
    }

    public static String forItem(String itemCode) {
        return ITEM_PREFIX + itemCode;
    }
}
