package com.caizhitong.module.label;

import java.time.LocalDate;

/** 一枚批次标签需要的数据。 */
public record LabelData(Long id, String batchCode, String itemCode, String itemName, String spec, String unit,
                        LocalDate expireDate, String location) {
}
