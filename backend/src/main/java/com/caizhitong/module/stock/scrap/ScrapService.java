package com.caizhitong.module.stock.scrap;

import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.ScrapReq;
import com.caizhitong.module.stock.ledger.Posting;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.module.stock.support.DocWriter;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 报废(docs/API.md §13): 按批次扣减(允许 ACTIVE / EXPIRED 批次), 数量归零时批次 status=SCRAPPED。
 * 原因写入单据 usage(用途/原因)与 remark。
 */
@Service
@RequiredArgsConstructor
public class ScrapService {
    private final StockLedgerService ledger;
    private final DocWriter docWriter;
    private final IdempotentExecutor executor;
    private final StockQueryService queryService;

    public DocDetailVO scrap(ScrapReq req, LoginUser user) {
        req.getLines().forEach(l -> StockSupport.checkQtyScale(l.getQty()));
        String docNo = docWriter.nextDocNo(StockConst.TXN_SCRAP);
        Long docId = executor.inTx(() -> {
            StockDocument doc = docWriter.newDoc(docNo, StockConst.TXN_SCRAP, user.id());
            doc.setUsage(req.getReason().trim());
            doc.setRemark(req.getReason().trim());
            doc.setAttachments(StockSupport.attachments(req.getAttachments()));
            docWriter.insert(doc);
            List<Posting> postings = req.getLines().stream()
                    .map(l -> new Posting().setBatchId(l.getBatchId()).setQty(l.getQty()).setIncrease(false).setRemark(l.getRemark()))
                    .toList();
            List<StockTransaction> txns = ledger.post(doc, StockConst.TXN_SCRAP, postings);
            docWriter.updateTotals(doc, txns);
            return doc.getId();
        });
        return queryService.docDetail(docId, null);
    }
}
