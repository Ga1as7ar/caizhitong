package com.caizhitong.module.stock.scan;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.StockBatch;
import com.caizhitong.domain.query.ViewQueryService;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;
import com.caizhitong.domain.vo.ScanCodes;
import com.caizhitong.module.stock.dto.ScanResultVO;
import com.caizhitong.module.stock.support.StockRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 扫码解析(高频接口)。识别顺序:
 * <ol>
 *   <li>{@code CZT:B:<batchCode>} → 批次(按 batch_code 唯一索引);</li>
 *   <li>{@code CZT:I:<itemCode>} → 材料(按 uk_item_code);</li>
 *   <li>裸 batchCode(B 开头) / 裸 itemCode(M 开头);</li>
 *   <li>厂商条码: 匹配 stock_batch.barcode(idx_batch_barcode)。</li>
 * </ol>
 * 每次请求 SQL 数为常数(定位 1~3 次 + ItemVO 1 次 + 批次 VO 1 次 + FEFO 列表 1 次), 全部走索引。
 */
@Service
@RequiredArgsConstructor
public class ScanService {
    private final StockRefMapper refMapper;
    private final ViewQueryService views;

    public ScanResultVO resolve(String raw) {
        if (raw == null || raw.isBlank()) throw new BizException(ErrorCode.SCAN_CODE_UNKNOWN);
        String code = raw.strip();
        if (code.length() > 256) throw new BizException(ErrorCode.SCAN_CODE_UNKNOWN);

        String upper = code.toUpperCase();
        if (upper.startsWith(ScanCodes.BATCH_PREFIX)) {
            StockBatch b = refMapper.selectBatchByCode(code.substring(ScanCodes.BATCH_PREFIX.length()).trim());
            if (b != null) return ofBatch(b);
        } else if (upper.startsWith(ScanCodes.ITEM_PREFIX)) {
            Long itemId = refMapper.selectItemIdByCode(code.substring(ScanCodes.ITEM_PREFIX.length()).trim());
            if (itemId != null) return ofItem(itemId);
        } else {
            if (code.charAt(0) == 'B' || code.charAt(0) == 'b') {
                StockBatch b = refMapper.selectBatchByCode(code);
                if (b != null) return ofBatch(b);
            }
            if (code.charAt(0) == 'M' || code.charAt(0) == 'm') {
                Long itemId = refMapper.selectItemIdByCode(code);
                if (itemId != null) return ofItem(itemId);
            }
        }
        // 兜底: 厂商条码 / 自定义二维码内容
        List<StockBatch> byBarcode = refMapper.selectBatchesByBarcode(code);
        if (!byBarcode.isEmpty()) return ofBatch(byBarcode.getFirst());
        throw new BizException(ErrorCode.SCAN_CODE_UNKNOWN, "无法识别的二维码/条码: " + (code.length() > 64 ? code.substring(0, 64) + "…" : code));
    }

    /** 盘点扫码: 仅解析到批次 ID。 */
    public Long resolveBatchId(String raw) {
        ScanResultVO r = resolve(raw);
        if (r.batch() == null) {
            throw new BizException(ErrorCode.SCAN_CODE_UNKNOWN, "盘点需扫描批次标签, 当前为材料码");
        }
        return r.batch().getId();
    }

    private ScanResultVO ofBatch(StockBatch b) {
        ItemVO item = views.item(b.getItemId());
        List<BatchVO> available = views.availableBatches(b.getItemId());
        // 常见情况: 扫到的批次可用, 已包含在 FEFO 列表中(同一 BatchVO 口径), 省去一次查询
        BatchVO batch = available.stream().filter(x -> x.getId().equals(b.getId())).findFirst()
                .orElseGet(() -> views.batch(b.getId()));
        return new ScanResultVO("BATCH", item, batch, available);
    }

    private ScanResultVO ofItem(Long itemId) {
        ItemVO item = views.item(itemId);
        return new ScanResultVO("ITEM", item, null, views.availableBatches(itemId));
    }
}
