package com.caizhitong.module.stock.approval;

import com.caizhitong.common.event.ApprovalDecidedEvent;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.mapper.StockDocumentMapper;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.outbound.OutboundService;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * 大额领用审批(docs/API.md §11)。
 * <ul>
 *   <li>approve: SELECT ... FOR UPDATE 锁单据头 → 按 payload 执行真实扣减 → COMPLETED。
 *       库存不足时整个事务回滚, 单据保持 PENDING_APPROVAL 并返回 4001。</li>
 *   <li>reject: 必填 comment → REJECTED。</li>
 *   <li>cancel: 申请人撤回自己的待审批单 → CANCELLED。</li>
 * </ul>
 * 权限: TEACHER 仅能审批自己负责项目或无负责人项目的单据, ADMIN 全部。
 */
@Service
@RequiredArgsConstructor
public class ApprovalService {
    private final StockRefMapper refMapper;
    private final StockDocumentMapper docMapper;
    private final OutboundService outboundService;
    private final IdempotentExecutor executor;
    private final StockQueryService queryService;
    private final ApplicationEventPublisher events;

    public DocDetailVO approve(Long docId, String comment, LoginUser approver) {
        executor.inTx(() -> {
            StockDocument doc = lockPending(docId);
            checkApprover(doc, approver);
            outboundService.executeApproved(doc);
            finish(doc, StockConst.DOC_COMPLETED, approver, comment);
            events.publishEvent(new ApprovalDecidedEvent(doc.getId(), doc.getDocNo(), doc.getApplicantId(), true, comment));
            return doc.getId();
        });
        return queryService.docDetail(docId, null);
    }

    public DocDetailVO reject(Long docId, String comment, LoginUser approver) {
        if (comment == null || comment.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "驳回需填写意见");
        }
        executor.inTx(() -> {
            StockDocument doc = lockPending(docId);
            checkApprover(doc, approver);
            finish(doc, StockConst.DOC_REJECTED, approver, comment.trim());
            events.publishEvent(new ApprovalDecidedEvent(doc.getId(), doc.getDocNo(), doc.getApplicantId(), false, comment.trim()));
            return doc.getId();
        });
        return queryService.docDetail(docId, null);
    }

    public DocDetailVO cancel(Long docId, LoginUser user) {
        executor.inTx(() -> {
            StockDocument doc = lockDoc(docId);
            if (doc == null || !doc.getApplicantId().equals(user.id())) {
                // 非本人: 统一 404, 避免枚举
                throw BizException.notFound("单据");
            }
            if (!StockConst.DOC_PENDING.equals(doc.getStatus())) {
                throw new BizException(ErrorCode.DOC_STATUS_INVALID, "仅待审批单据可撤回");
            }
            docMapper.update(null, new LambdaUpdateWrapper<StockDocument>()
                    .set(StockDocument::getStatus, StockConst.DOC_CANCELLED)
                    .set(StockDocument::getUpdatedAt, OffsetDateTime.now())
                    .eq(StockDocument::getId, docId));
            return docId;
        });
        return queryService.docDetail(docId, null);
    }

    /** 行锁锁定单据头后读取最新状态(同一单据的审批/驳回/撤回串行化)。 */
    private StockDocument lockDoc(Long docId) {
        if (refMapper.lockDocId(docId) == null) return null;
        return docMapper.selectById(docId);
    }

    private StockDocument lockPending(Long docId) {
        StockDocument doc = lockDoc(docId);
        if (doc == null || !StockConst.TXN_OUT.equals(doc.getDocType())) {
            throw BizException.notFound("待审批单据");
        }
        if (!StockConst.DOC_PENDING.equals(doc.getStatus())) {
            throw new BizException(ErrorCode.DOC_STATUS_INVALID, "单据当前状态为 " + doc.getStatus() + ", 不能审批");
        }
        return doc;
    }

    private void checkApprover(StockDocument doc, LoginUser approver) {
        if (approver.isAdmin()) return;
        if (approver.role() != Role.TEACHER) throw new BizException(ErrorCode.FORBIDDEN);
        Long owner = doc.getProjectNo() == null ? null : refMapper.selectProjectOwner(doc.getProjectNo());
        if (owner != null && !owner.equals(approver.id())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能审批自己负责项目的领用单");
        }
    }

    private void finish(StockDocument doc, String status, LoginUser approver, String comment) {
        OffsetDateTime now = OffsetDateTime.now();
        docMapper.update(null, new LambdaUpdateWrapper<StockDocument>()
                .set(StockDocument::getStatus, status)
                .set(StockDocument::getApproverId, approver.id())
                .set(StockDocument::getApprovedAt, now)
                .set(StockDocument::getApproveComment, comment == null || comment.isBlank() ? null : comment.trim())
                .set(StockDocument::getUpdatedAt, now)
                .eq(StockDocument::getId, doc.getId()));
    }
}
