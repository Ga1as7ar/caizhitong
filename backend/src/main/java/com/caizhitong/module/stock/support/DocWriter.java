package com.caizhitong.module.stock.support;

import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.domain.mapper.StockDocumentMapper;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** 单据头创建/汇总与幂等键查询。 */
@Component
@RequiredArgsConstructor
public class DocWriter {
    private final DocNoGenerator docNoGenerator;
    private final StockDocumentMapper docMapper;
    private final DocTotalsMapper totalsMapper;

    /**
     * 生成单号。<b>请在业务事务之外调用</b>: doc_sequence 的 UPSERT 会持有行锁直到事务结束,
     * 若在长事务中调用会把同类单据的提交串行化。代价是失败回滚的单据会留下号段空洞(可接受)。
     */
    public String nextDocNo(String docType) {
        return docNoGenerator.next(StockConst.docPrefix(docType));
    }

    public StockDocument newDoc(String docNo, String docType, Long applicantId) {
        StockDocument d = new StockDocument();
        d.setDocNo(docNo);
        d.setDocType(docType);
        d.setStatus(StockConst.DOC_COMPLETED);
        d.setApplicantId(applicantId);
        d.setSource(StockConst.SOURCE_MANUAL);
        d.setTotalQty(BigDecimal.ZERO);
        d.setTotalAmount(BigDecimal.ZERO);
        d.setAttachments(StockSupport.attachments(null));
        return d;
    }

    public void insert(StockDocument d) {
        docMapper.insert(d);
    }

    /** 由事务明细回写单据合计(数量/金额按带符号求和)。 */
    public void updateTotals(StockDocument d, List<StockTransaction> txns) {
        BigDecimal qty = BigDecimal.ZERO;
        BigDecimal amount = BigDecimal.ZERO;
        for (StockTransaction t : txns) {
            qty = qty.add(t.getQty());
            amount = amount.add(t.getAmount());
        }
        d.setTotalQty(qty);
        d.setTotalAmount(amount);
        totalsMapper.updateTotals(d.getId(), qty, amount);
    }

    /** 按 (申请人, 幂等键) 查已存在单据 ID; key 为空返回 null。 */
    public Long findByIdempotencyKey(Long applicantId, String key) {
        if (key == null || key.isBlank()) return null;
        return totalsMapper.selectIdByIdem(applicantId, key);
    }

    public static BigDecimal amount(BigDecimal qty, BigDecimal price) {
        return StockLedgerService.amount(qty, price);
    }

    @Mapper
    public interface DocTotalsMapper {
        @Update("UPDATE stock_document SET total_qty = #{qty}, total_amount = #{amount}, updated_at = now() WHERE id = #{id}")
        int updateTotals(@Param("id") Long id, @Param("qty") BigDecimal qty, @Param("amount") BigDecimal amount);

        @Select("SELECT id FROM stock_document WHERE applicant_id = #{applicantId} AND idempotency_key = #{key}")
        Long selectIdByIdem(@Param("applicantId") Long applicantId, @Param("key") String key);
    }
}
