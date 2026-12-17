package com.caizhitong.module.stock.query;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.DocVO;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.dto.TxnVO;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 单据/流水/批次查询(docs/API.md §8 §12 §14)。 */
@Service
@RequiredArgsConstructor
public class StockQueryService {
    private final StockQueryMapper mapper;

    /** 是否只能看自己的数据: 学生(及游客)强制本人。 */
    public static boolean selfOnly(LoginUser u) {
        return u.role() == Role.STUDENT || u.role() == Role.GUEST;
    }

    /**
     * 单据详情。viewer 为空表示内部调用(不做权限检查)。
     * 学生只能看本人单据; 其他角色(实验员/教师/采购员/管理员)可查看全部, 满足审计追溯。
     */
    public DocDetailVO docDetail(Long id, LoginUser viewer) {
        DocDetailVO d = mapper.selectDoc(id);
        if (d == null) throw BizException.notFound("单据");
        if (viewer != null && selfOnly(viewer) && !viewer.id().equals(d.getApplicantId())) {
            // 返回 404 而非 403, 避免枚举他人单据 ID
            throw BizException.notFound("单据");
        }
        d.setLines(mapper.selectTxnsByDoc(id));
        if (StockConst.DOC_PENDING.equals(d.getStatus()) && d.getPayload() != null) {
            d.setPendingLines(pendingLines(d.getPayload()));
        }
        return d;
    }

    static List<DocDetailVO.PendingLine> pendingLines(JsonNode payload) {
        List<DocDetailVO.PendingLine> out = new ArrayList<>();
        JsonNode lines = payload.get("lines");
        if (lines == null) return out;
        for (JsonNode n : lines) {
            DocDetailVO.PendingLine p = new DocDetailVO.PendingLine();
            p.setItemId(n.path("itemId").asLong());
            p.setItemName(n.path("itemName").asText(null));
            p.setBatchId(n.hasNonNull("batchId") ? n.get("batchId").asLong() : null);
            p.setQty(dec(n, "qty"));
            p.setUnitPrice(dec(n, "unitPrice"));
            p.setAmount(dec(n, "amount"));
            out.add(p);
        }
        return out;
    }

    private static BigDecimal dec(JsonNode n, String f) {
        return n.hasNonNull(f) ? new BigDecimal(n.get(f).asText()) : null;
    }

    public PageResult<DocVO> docs(StockQueries.DocQuery q, LoginUser u) {
        Long applicant = q.getApplicantId();
        if (selfOnly(u) || Boolean.TRUE.equals(q.getMine())) {
            applicant = u.id();
        }
        return PageResult.of(mapper.selectDocPage(q.toPage(), applicant, upper(q.getDocType()), upper(q.getStatus()),
                blank(q.getProjectNo()), StockSupport.parseFrom(q.getFrom()), StockSupport.parseTo(q.getTo()),
                StockSupport.like(q.getKeyword()), false, null));
    }

    /** 审批列表: TEACHER 看自己负责项目 + 无负责人项目; ADMIN 看全部。 */
    public PageResult<DocVO> approvals(StockQueries.StatusQuery q, LoginUser u) {
        String status = q.getStatus() == null || q.getStatus().isBlank() ? StockConst.DOC_PENDING : upper(q.getStatus());
        Long teacher = u.isAdmin() ? null : u.id();
        return PageResult.of(mapper.selectDocPage(q.toPage(), null, StockConst.TXN_OUT, status, null, null, null, null,
                true, teacher));
    }

    public PageResult<TxnVO> transactions(StockQueries.TxnQuery q, LoginUser u) {
        Long userId = q.getUserId();
        if (selfOnly(u) || Boolean.TRUE.equals(q.getMine())) {
            userId = u.id();
        }
        return PageResult.of(mapper.selectTxnPage(q.toPage(), StockSupport.parseFrom(q.getFrom()), StockSupport.parseTo(q.getTo()),
                userId, upper(q.getTxnType()), q.getItemId(), blank(q.getProjectNo()), blank(q.getSemesterCode())));
    }

    public PageResult<TxnVO> returnable(StockQueries.KeywordQuery q, LoginUser u) {
        return PageResult.of(mapper.selectReturnable(q.toPage(), u.id(), StockSupport.like(q.getKeyword())));
    }

    public PageResult<BatchVO> batches(StockQueries.BatchQuery q) {
        return PageResult.of(mapper.selectBatchPage(q.toPage(), q.getItemId(), upper(q.getStatus()), q.getExpireBefore(),
                StockSupport.like(q.getKeyword())));
    }

    /** 批次流水: 学生只看到本人在该批次上的事务。 */
    public List<TxnVO> batchTransactions(Long batchId, LoginUser u) {
        return mapper.selectTxnsByBatch(batchId, selfOnly(u) ? u.id() : null);
    }

    private static String upper(String s) {
        return s == null || s.isBlank() ? null : s.trim().toUpperCase();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
