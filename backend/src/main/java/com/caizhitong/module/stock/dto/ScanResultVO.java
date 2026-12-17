package com.caizhitong.module.stock.dto;

import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;

import java.util.List;

/** 扫码解析结果(docs/API.md §7)。type = BATCH | ITEM。 */
public record ScanResultVO(String type, ItemVO item, BatchVO batch, List<BatchVO> availableBatches) {
}
