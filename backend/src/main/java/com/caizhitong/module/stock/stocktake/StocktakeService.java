package com.caizhitong.module.stock.stocktake;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.MaterialCategory;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.domain.entity.Stocktake;
import com.caizhitong.domain.mapper.StocktakeMapper;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.dto.StocktakeDetailVO;
import com.caizhitong.module.stock.dto.StocktakeLineVO;
import com.caizhitong.module.stock.dto.StocktakeReqs;
import com.caizhitong.module.stock.dto.StocktakeVO;
import com.caizhitong.module.stock.ledger.Posting;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.query.StockQueryMapper;
import com.caizhitong.module.stock.scan.ScanService;
import com.caizhitong.module.stock.support.DocWriter;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 盘点(docs/API.md §15)。
 *
 * <h3>调整口径(设计选择)</h3>
 * complete 时对每个已盘行计算 调整量 = 实盘数 − <b>批次当前账面数</b>(而非快照账面数):
 * 盘点期间若发生了领用/归还, 以"把账面调整为实盘数"为目标, 不会把期间的正常出入库重复计入差异。
 * 未录入实盘数的行视为未盘, 不调整。
 * <p>
 * ADJUST 事务 qty <b>带符号</b>: 盘盈为正(回加批次), 盘亏为负(扣减批次), amount 同号;
 * balance_after 为批次调整后结存; remark 注明"盘盈/盘亏 + 盘点单号"。
 * 全部差异汇总为一张 ADJUST 单据(total_qty/total_amount 为带符号净额), 关联到 stocktake.adjust_doc_id。
 * 盘亏扣到 0 的批次状态置为 DEPLETED; 盘盈的 DEPLETED 批次恢复 ACTIVE。
 */
@Service
@RequiredArgsConstructor
public class StocktakeService {
    private final StocktakeMapper stocktakeMapper;
    private final StocktakeMapper2 stMapper;
    private final StockQueryMapper queryMapper;
    private final StockRefMapper refMapper;
    private final StockLedgerService ledger;
    private final DocWriter docWriter;
    private final DocNoGenerator docNoGenerator;
    private final IdempotentExecutor executor;
    private final ScanService scanService;

    public PageResult<StocktakeVO> page(StockQueries.StatusQuery q) {
        String status = q.getStatus() == null || q.getStatus().isBlank() ? null : q.getStatus().trim().toUpperCase();
        return PageResult.of(queryMapper.selectStocktakePage(q.toPage(), status));
    }

    public StocktakeDetailVO detail(Long id) {
        StocktakeDetailVO d = queryMapper.selectStocktake(id);
        if (d == null) throw BizException.notFound("盘点单");
        d.setLines(queryMapper.selectStocktakeLines(id, null));
        return d;
    }

    public StocktakeDetailVO create(StocktakeReqs.Create req, LoginUser user) {
        String pathLike = null;
        if (req.getCategoryId() != null) {
            MaterialCategory c = refMapper.selectCategory(req.getCategoryId());
            if (c == null) throw BizException.notFound("类目");
            pathLike = c.getPath().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        }
        String no = docNoGenerator.next("ST");
        String finalPathLike = pathLike;
        Long id = executor.inTx(() -> {
            Stocktake st = new Stocktake();
            st.setStocktakeNo(no);
            st.setTitle(req.getTitle().trim());
            st.setStatus(StockConst.ST_IN_PROGRESS);
            st.setCategoryId(req.getCategoryId());
            st.setCreatorId(user.id());
            st.setRemark(req.getRemark());
            stocktakeMapper.insert(st);
            stMapper.snapshot(st.getId(), finalPathLike);
            return st.getId();
        });
        return detail(id);
    }

    public StocktakeLineVO updateLine(Long id, Long lineId, StocktakeReqs.LineUpdate req, LoginUser user) {
        StockSupport.checkQtyScaleAllowZero(req.getActualQty());
        executor.inTx(() -> {
            requireInProgress(id);
            if (stMapper.updateLine(id, lineId, req.getActualQty(), user.id(), req.getRemark()) != 1) {
                throw BizException.notFound("盘点明细");
            }
            return lineId;
        });
        return line(id, lineId);
    }

    public StocktakeLineVO scan(Long id, StocktakeReqs.Scan req, LoginUser user) {
        StockSupport.checkQtyScaleAllowZero(req.getActualQty());
        Long batchId = scanService.resolveBatchId(req.getCode());
        Long lineId = stMapper.selectLineIdByBatch(id, batchId);
        if (lineId == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "该批次不在本次盘点范围内");
        }
        StocktakeReqs.LineUpdate u = new StocktakeReqs.LineUpdate();
        u.setActualQty(req.getActualQty());
        return updateLine(id, lineId, u, user);
    }

    public StocktakeDetailVO complete(Long id, LoginUser user) {
        String docNo = docWriter.nextDocNo(StockConst.TXN_ADJUST);
        executor.inTx(() -> {
            Stocktake st = requireInProgress(id);
            List<Posting> postings = new ArrayList<>();
            for (Map<String, Object> r : stMapper.selectCheckedLines(id)) {
                BigDecimal actual = (BigDecimal) r.get("actual_qty");
                BigDecimal current = (BigDecimal) r.get("current_qty");
                BigDecimal diff = actual.subtract(current);
                if (diff.signum() == 0) continue;
                String status = (String) r.get("status");
                if (StockConst.BATCH_SCRAPPED.equals(status)) {
                    throw new BizException(ErrorCode.BATCH_UNAVAILABLE, "批次已报废, 无法盘点调整(批次ID " + r.get("batch_id") + ")");
                }
                boolean gain = diff.signum() > 0;
                postings.add(new Posting().setBatchId(((Number) r.get("batch_id")).longValue()).setQty(diff.abs())
                        .setIncrease(gain).setSignedNegative(!gain)
                        .setRemark((gain ? "盘盈" : "盘亏") + " " + diff.abs().stripTrailingZeros().toPlainString()
                                + " (盘点单 " + st.getStocktakeNo() + ")"));
            }
            Long adjustDocId = null;
            if (!postings.isEmpty()) {
                StockDocument doc = docWriter.newDoc(docNo, StockConst.TXN_ADJUST, user.id());
                doc.setUsage("盘点调整");
                doc.setRemark("盘点单 " + st.getStocktakeNo() + " " + st.getTitle());
                docWriter.insert(doc);
                List<StockTransaction> txns = ledger.post(doc, StockConst.TXN_ADJUST, postings);
                docWriter.updateTotals(doc, txns);
                adjustDocId = doc.getId();
            }
            stMapper.finish(id, StockConst.ST_COMPLETED, adjustDocId);
            return id;
        });
        return detail(id);
    }

    public StocktakeDetailVO cancel(Long id) {
        executor.inTx(() -> {
            requireInProgress(id);
            stMapper.finish(id, StockConst.ST_CANCELLED, null);
            return id;
        });
        return detail(id);
    }

    private Stocktake requireInProgress(Long id) {
        String status = stMapper.lockStatus(id);
        if (status == null) throw BizException.notFound("盘点单");
        if (!StockConst.ST_IN_PROGRESS.equals(status)) {
            throw new BizException(ErrorCode.STOCKTAKE_STATUS_INVALID, "盘点单已" + (StockConst.ST_COMPLETED.equals(status) ? "完成" : "作废"));
        }
        return stocktakeMapper.selectById(id);
    }

    private StocktakeLineVO line(Long id, Long lineId) {
        List<StocktakeLineVO> l = queryMapper.selectStocktakeLines(id, lineId);
        if (l.isEmpty()) throw BizException.notFound("盘点明细");
        return l.getFirst();
    }
}
