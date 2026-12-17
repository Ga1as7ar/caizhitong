package com.caizhitong.module.stock.returns;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.ReturnReq;
import com.caizhitong.module.stock.ledger.Posting;
import com.caizhitong.module.stock.ledger.StockLedgerMapper;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.module.stock.support.DocWriter;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 归还(docs/API.md §12), 支持部分归还。
 * <ul>
 *   <li>权限: 原领用人本人, 或 LAB_ADMIN/ADMIN 代为登记;</li>
 *   <li>防超还: UPDATE stock_transaction SET returned_qty = returned_qty + ? WHERE ... AND qty - returned_qty >= ? (4004);</li>
 *   <li>回加原批次(DEPLETED 恢复 ACTIVE), RETURN 事务 ref_txn_id 指向原 OUT, 项目/学期/用途/单价继承原 OUT,
 *       user_id 记为原领用人(保证按人统计"OUT-RETURN"口径正确), 操作人记在单据 applicant_id;</li>
 *   <li>归还单 ref_doc_id 指向第一行对应的原领用单。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ReturnService {
    private final StockRefMapper refMapper;
    private final StockLedgerMapper ledgerMapper;
    private final StockLedgerService ledger;
    private final DocWriter docWriter;
    private final IdempotentExecutor executor;
    private final StockQueryService queryService;

    public DocDetailVO submit(ReturnReq req, String idemKey, LoginUser user) {
        StockSupport.checkIdempotencyKey(idemKey);
        req.getLines().forEach(l -> StockSupport.checkQtyScale(l.getQty()));
        String docNo = docWriter.nextDocNo(StockConst.TXN_RETURN);
        Long docId = executor.execute(user.id(), idemKey, () -> doSubmit(req, idemKey, user, docNo));
        return queryService.docDetail(docId, null);
    }

    private Long doSubmit(ReturnReq req, String idemKey, LoginUser user, String docNo) {
        List<Long> ids = req.getLines().stream().map(ReturnReq.Line::getOutTxnId).distinct().toList();
        Map<Long, StockTransaction> outs = refMapper.selectTxns(ids).stream()
                .collect(Collectors.toMap(StockTransaction::getId, Function.identity()));
        boolean admin = user.isAdmin() || user.role() == Role.LAB_ADMIN;
        for (ReturnReq.Line l : req.getLines()) {
            StockTransaction out = outs.get(l.getOutTxnId());
            if (out == null || !StockConst.TXN_OUT.equals(out.getTxnType())) {
                throw BizException.notFound("领用记录(ID " + l.getOutTxnId() + ")");
            }
            if (!admin && !out.getUserId().equals(user.id())) {
                throw new BizException(ErrorCode.FORBIDDEN, "只能归还本人的领用记录");
            }
        }
        StockTransaction firstOut = outs.get(req.getLines().getFirst().getOutTxnId());

        StockDocument doc = docWriter.newDoc(docNo, StockConst.TXN_RETURN, user.id());
        doc.setRefDocId(firstOut.getDocId());
        doc.setProjectNo(firstOut.getProjectNo());
        doc.setCourseCode(firstOut.getCourseCode());
        doc.setSemesterCode(firstOut.getSemesterCode());
        doc.setUsage(firstOut.getUsage());
        doc.setRemark(req.getRemark());
        doc.setAttachments(StockSupport.attachments(req.getAttachments()));
        doc.setIdempotencyKey(idemKey == null || idemKey.isBlank() ? null : idemKey.trim());
        docWriter.insert(doc);

        // 先按原事务 ID 升序条件更新 returned_qty(固定加锁顺序), 再统一回加批次
        List<ReturnReq.Line> sorted = new ArrayList<>(req.getLines());
        sorted.sort(Comparator.comparing(ReturnReq.Line::getOutTxnId));
        for (ReturnReq.Line l : sorted) {
            if (ledgerMapper.addReturnedQty(l.getOutTxnId(), l.getQty()) != 1) {
                StockTransaction out = outs.get(l.getOutTxnId());
                throw new BizException(ErrorCode.RETURN_EXCEEDED, "归还数量超过可归还数量(领用记录 " + l.getOutTxnId()
                        + ", 领用 " + out.getQty().stripTrailingZeros().toPlainString() + ")");
            }
        }
        List<Posting> postings = new ArrayList<>();
        for (ReturnReq.Line l : req.getLines()) {
            StockTransaction out = outs.get(l.getOutTxnId());
            postings.add(new Posting().setBatchId(out.getBatchId()).setQty(l.getQty()).setIncrease(true)
                    .setUnitPrice(out.getUnitPrice()).setRefTxnId(out.getId()).setUserId(out.getUserId())
                    .setProjectNo(out.getProjectNo()).setCourseCode(out.getCourseCode())
                    .setSemesterCode(out.getSemesterCode()).setUsage(out.getUsage()).setRemark(l.getRemark()));
        }
        List<StockTransaction> txns = ledger.post(doc, StockConst.TXN_RETURN, postings);
        docWriter.updateTotals(doc, txns);
        return doc.getId();
    }
}
