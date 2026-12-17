package com.caizhitong.module.stock.inbound;

import com.caizhitong.common.event.InboundCompletedEvent;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.StockBatch;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.domain.vo.ScanCodes;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.InboundReq;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.module.stock.support.DocWriter;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 入库(docs/API.md §9): 每行生成一个新批次 + 一条 IN 事务。 */
@Service
@RequiredArgsConstructor
public class InboundService {
    private final StockRefMapper refMapper;
    private final StockLedgerService ledger;
    private final DocWriter docWriter;
    private final DocNoGenerator docNoGenerator;
    private final IdempotentExecutor executor;
    private final StockQueryService queryService;
    private final ApplicationEventPublisher events;

    /** 行级校验错误(行号从 1 开始, 对应请求 lines 下标+1 或 Excel 行号)。 */
    public record LineError(int row, String message) {
    }

    /**
     * 校验入库请求, 返回全部行错误(不抛异常), 供 JSON 提交与 Excel 导入共用。
     *
     * @param rowNumbers 每行对应的展示行号(Excel 行号), 为空时用下标+1
     */
    public List<LineError> validate(InboundReq req, List<Integer> rowNumbers) {
        List<LineError> errors = new ArrayList<>();
        if (req.getSupplierId() != null && !refMapper.supplierExists(req.getSupplierId())) {
            errors.add(new LineError(0, "供应商不存在"));
        }
        Set<Long> ids = req.getLines().stream().map(InboundReq.Line::getItemId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, MaterialItem> items = ids.isEmpty() ? Map.of()
                : refMapper.selectItems(ids).stream().collect(Collectors.toMap(MaterialItem::getId, Function.identity()));
        Set<Long> checkedSuppliers = new HashSet<>();
        for (int i = 0; i < req.getLines().size(); i++) {
            InboundReq.Line l = req.getLines().get(i);
            int row = rowNumbers == null ? i + 1 : rowNumbers.get(i);
            if (l.getItemId() == null || !items.containsKey(l.getItemId())) {
                errors.add(new LineError(row, "材料不存在"));
                continue;
            }
            if (l.getQty() == null || l.getQty().signum() <= 0) {
                errors.add(new LineError(row, "数量必须大于 0"));
            } else if (l.getQty().stripTrailingZeros().scale() > 3) {
                errors.add(new LineError(row, "数量最多 3 位小数"));
            }
            if (l.getUnitPrice() != null && (l.getUnitPrice().signum() < 0 || l.getUnitPrice().stripTrailingZeros().scale() > 2)) {
                errors.add(new LineError(row, "单价必须 ≥ 0 且最多 2 位小数"));
            }
            if (l.getProductionDate() != null && l.getExpireDate() != null && l.getExpireDate().isBefore(l.getProductionDate())) {
                errors.add(new LineError(row, "有效期不能早于生产日期"));
            }
            if (l.getSupplierId() != null && checkedSuppliers.add(l.getSupplierId()) && !refMapper.supplierExists(l.getSupplierId())) {
                errors.add(new LineError(row, "供应商不存在"));
            }
        }
        return errors;
    }

    public DocDetailVO inbound(InboundReq req, LoginUser user) {
        return inbound(req, user, null);
    }

    public DocDetailVO inbound(InboundReq req, LoginUser user, String forcedSource) {
        List<LineError> errors = validate(req, null);
        if (!errors.isEmpty()) {
            LineError e = errors.getFirst();
            throw new BizException(com.caizhitong.common.exception.ErrorCode.VALIDATION_FAILED,
                    (e.row() > 0 ? "第 " + e.row() + " 行: " : "") + e.message(), errors);
        }
        String source = forcedSource != null ? forcedSource : StockSupport.inSource(req.getSource());
        // 单号/批次号在事务外生成(避免持有 doc_sequence 行锁)
        String docNo = docWriter.nextDocNo(StockConst.TXN_IN);
        List<String> batchCodes = new ArrayList<>(req.getLines().size());
        for (int i = 0; i < req.getLines().size(); i++) {
            batchCodes.add(docNoGenerator.batchCode());
        }
        Long docId = executor.inTx(() -> doInbound(req, user, source, docNo, batchCodes));
        return queryService.docDetail(docId, null);
    }

    private Long doInbound(InboundReq req, LoginUser user, String source, String docNo, List<String> batchCodes) {
        Set<Long> ids = req.getLines().stream().map(InboundReq.Line::getItemId).collect(Collectors.toSet());
        Map<Long, MaterialItem> items = refMapper.selectItems(ids).stream()
                .collect(Collectors.toMap(MaterialItem::getId, Function.identity()));

        StockDocument doc = docWriter.newDoc(docNo, StockConst.TXN_IN, user.id());
        doc.setSource(source);
        doc.setSupplierId(req.getSupplierId());
        doc.setRemark(req.getRemark());
        doc.setAttachments(StockSupport.attachments(req.getAttachments()));
        docWriter.insert(doc);

        List<StockLedgerService.NewBatch> nbs = new ArrayList<>();
        for (int i = 0; i < req.getLines().size(); i++) {
            InboundReq.Line l = req.getLines().get(i);
            MaterialItem item = items.get(l.getItemId());
            if (item == null) throw BizException.notFound("材料(ID " + l.getItemId() + ")");
            String batchCode = batchCodes.get(i);
            StockBatch b = new StockBatch();
            b.setItemId(item.getId());
            b.setBatchCode(batchCode);
            b.setBarcode(l.getBarcode() != null && !l.getBarcode().isBlank() ? l.getBarcode().trim() : ScanCodes.forBatch(batchCode));
            b.setQuantity(l.getQty());
            b.setUnitPrice(l.getUnitPrice() != null ? l.getUnitPrice() : nz(item.getUnitPrice()));
            b.setProductionDate(l.getProductionDate());
            b.setExpireDate(l.getExpireDate());
            b.setLocation(l.getLocation() != null && !l.getLocation().isBlank() ? l.getLocation().trim() : item.getLocation());
            b.setSupplierId(l.getSupplierId() != null ? l.getSupplierId() : req.getSupplierId());
            nbs.add(new StockLedgerService.NewBatch(b, item.getCategoryId(), null));
        }
        List<StockTransaction> txns = ledger.inbound(doc, nbs);
        docWriter.updateTotals(doc, txns);
        events.publishEvent(new InboundCompletedEvent(doc.getId(), doc.getDocNo(), user.id(), txns.size(), doc.getTotalAmount()));
        return doc.getId();
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
