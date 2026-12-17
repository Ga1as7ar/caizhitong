package com.caizhitong.module.stock.outbound;

import com.caizhitong.common.config.JsonbTypeHandler;
import com.caizhitong.common.event.ApprovalRequestedEvent;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.Project;
import com.caizhitong.domain.entity.StockDocument;
import com.caizhitong.domain.entity.StockTransaction;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.OutboundCheckVO;
import com.caizhitong.module.stock.dto.OutboundReq;
import com.caizhitong.module.stock.ledger.Posting;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.module.stock.support.DocWriter;
import com.caizhitong.module.stock.support.IdempotentExecutor;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.module.stock.support.StockSupport;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** 领用(docs/API.md §10)。 */
@Service
@RequiredArgsConstructor
public class OutboundService {
    private final OutboundPlanner planner;
    private final QuotaService quotaService;
    private final StockRefMapper refMapper;
    private final com.caizhitong.module.stock.support.StockRefCache refCache;
    private final StockLedgerService ledger;
    private final DocWriter docWriter;
    private final IdempotentExecutor executor;
    private final StockQueryService queryService;
    private final ApplicationEventPublisher events;

    /** 预检: 不落库、不加锁, 返回所有问题。 */
    public OutboundCheckVO check(OutboundReq req, LoginUser user) {
        List<OutboundCheckVO.Problem> problems = new ArrayList<>();
        try {
            resolveProject(req.getProjectNo());
            resolveSemester(req.getSemesterCode());
        } catch (BizException e) {
            problems.add(new OutboundCheckVO.Problem(null, null, e.getMessage()));
        }
        OutboundPlanner.Plan plan = planner.plan(toReqLines(req));
        plan.problems().forEach(p -> problems.add(new OutboundCheckVO.Problem(p.itemId(), p.itemName(), p.message())));
        BigDecimal total = plan.totalAmount();
        boolean student = user.role() == Role.STUDENT;
        BigDecimal used = null;
        BigDecimal quota = null;
        if (student) {
            QuotaService.QuotaInfo info = quotaService.info(user.id());
            used = info.used();
            quota = info.quota();
            if (quotaService.exceeds(info, total)) {
                problems.add(new OutboundCheckVO.Problem(null, null, String.format("超出个人月度领用限额: 限额 %s 元, 本月已领 %s 元, 本单 %s 元",
                        quota.toPlainString(), used.toPlainString(), total.toPlainString())));
            }
        } else {
            used = quotaService.info(user.id()).used();
        }
        boolean needApproval = student && total.compareTo(quotaService.approvalThreshold()) > 0;
        return new OutboundCheckVO(problems.isEmpty(), needApproval, total, used, quota, problems);
    }

    /** 提交领用。幂等键重复时返回首单。 */
    public DocDetailVO submit(OutboundReq req, String idemKey, LoginUser user) {
        StockSupport.checkIdempotencyKey(idemKey);
        String source = StockSupport.outSource(req.getSource());
        String docNo = docWriter.nextDocNo(StockConst.TXN_OUT);
        Long docId = executor.execute(user.id(), idemKey, () -> doSubmit(req, idemKey, user, source, docNo));
        return queryService.docDetail(docId, null);
    }

    private Long doSubmit(OutboundReq req, String idemKey, LoginUser user, String source, String docNo) {
        Project project = resolveProject(req.getProjectNo());
        String semester = resolveSemester(req.getSemesterCode());
        List<OutboundPlanner.ReqLine> reqLines = toReqLines(req);
        OutboundPlanner.Plan plan = planner.plan(reqLines);
        throwIfProblems(plan);

        boolean student = user.role() == Role.STUDENT;
        BigDecimal total = plan.totalAmount();
        if (student) {
            quotaService.lockAndCheck(user.id(), total);
        }
        boolean needApproval = student && total.compareTo(quotaService.approvalThreshold()) > 0;

        StockDocument doc = docWriter.newDoc(docNo, StockConst.TXN_OUT, user.id());
        doc.setProjectNo(project.getProjectNo());
        doc.setCourseCode(blankToNull(req.getCourseCode()) != null ? req.getCourseCode().trim() : project.getCourseCode());
        doc.setSemesterCode(semester);
        doc.setUsage(req.getUsage().trim());
        doc.setSource(source);
        doc.setRemark(req.getRemark());
        doc.setIdempotencyKey(blankToNull(idemKey));
        if (needApproval) {
            doc.setStatus(StockConst.DOC_PENDING);
            doc.setPayload(buildPayload(reqLines, plan));
            doc.setTotalQty(reqLines.stream().map(OutboundPlanner.ReqLine::qty).reduce(BigDecimal.ZERO, BigDecimal::add));
            doc.setTotalAmount(total);
            docWriter.insert(doc);
            events.publishEvent(new ApprovalRequestedEvent(doc.getId(), doc.getDocNo(), user.id(), project.getOwnerId(), total));
            return doc.getId();
        }
        // 合计在插入单据头时一次写入(规划结果即记账结果, 单价不可变), 避免在持有批次热点行锁期间再 UPDATE 单据头
        doc.setTotalQty(plan.allocs().stream().map(OutboundPlanner.Alloc::qty).reduce(BigDecimal.ZERO, BigDecimal::add));
        doc.setTotalAmount(total);
        docWriter.insert(doc);
        ledger.post(doc, StockConst.TXN_OUT, toPostings(plan));
        return doc.getId();
    }

    /** 审批通过时执行真实扣减(在调用方事务内)。payload 中未指定批次的行按当前 FEFO 重新分配。 */
    public List<StockTransaction> executeApproved(StockDocument doc) {
        List<OutboundPlanner.ReqLine> lines = parsePayload(doc.getPayload());
        OutboundPlanner.Plan plan = planner.plan(lines);
        throwIfProblems(plan);
        boolean applicantIsStudent = Role.STUDENT.name().equals(refMapper.selectUserRole(doc.getApplicantId()));
        if (applicantIsStudent) {
            // 审批通过即形成真实 OUT, 重新校验限额, 保证账面领用金额永不超限
            quotaService.lockAndCheck(doc.getApplicantId(), plan.totalAmount());
        }
        List<StockTransaction> txns = ledger.post(doc, StockConst.TXN_OUT, toPostings(plan));
        docWriter.updateTotals(doc, txns);
        return txns;
    }

    public static List<OutboundPlanner.ReqLine> parsePayload(JsonNode payload) {
        List<OutboundPlanner.ReqLine> out = new ArrayList<>();
        if (payload == null || !payload.has("lines")) {
            throw new BizException(ErrorCode.DOC_STATUS_INVALID, "待审批单据缺少申请明细");
        }
        for (JsonNode n : payload.get("lines")) {
            out.add(new OutboundPlanner.ReqLine(n.get("itemId").asLong(),
                    n.hasNonNull("batchId") ? n.get("batchId").asLong() : null,
                    new BigDecimal(n.get("qty").asText())));
        }
        return out;
    }

    private static JsonNode buildPayload(List<OutboundPlanner.ReqLine> lines, OutboundPlanner.Plan plan) {
        ObjectNode root = JsonbTypeHandler.MAPPER.createObjectNode();
        ArrayNode arr = root.putArray("lines");
        for (int i = 0; i < lines.size(); i++) {
            OutboundPlanner.ReqLine l = lines.get(i);
            MaterialItem item = plan.items().get(l.itemId());
            BigDecimal amount = plan.lineAmount(i);
            ObjectNode n = arr.addObject();
            n.put("itemId", l.itemId());
            n.put("itemName", item.getName());
            if (l.batchId() != null) n.put("batchId", l.batchId());
            n.put("qty", l.qty());
            // FEFO 拆多批次时单价为加权平均, 仅用于展示; 审批通过后以实际批次单价记账
            n.put("unitPrice", amount.divide(l.qty(), 2, RoundingMode.HALF_UP));
            n.put("amount", amount);
        }
        return root;
    }

    private static List<Posting> toPostings(OutboundPlanner.Plan plan) {
        return plan.allocs().stream()
                .map(a -> new Posting().setBatchId(a.batchId()).setQty(a.qty()).setIncrease(false).setAutoAllocated(a.auto())
                        // 批次单价入库后不可变, 规划时读取的单价即记账单价; 提前给出可让记账核心在进入热点行前写月度聚合
                        .setUnitPrice(a.unitPrice()))
                .toList();
    }

    private static void throwIfProblems(OutboundPlanner.Plan plan) {
        if (!plan.ok()) {
            OutboundPlanner.Problem first = plan.problems().getFirst();
            String prefix = first.itemName() == null ? "" : first.itemName() + ": ";
            throw new BizException(first.code(), prefix + first.message(), plan.problems().stream()
                    .map(p -> new OutboundCheckVO.Problem(p.itemId(), p.itemName(), p.message())).toList());
        }
    }

    private Project resolveProject(String projectNo) {
        if (projectNo == null || projectNo.isBlank()) throw BizException.badRequest("项目号不能为空");
        Project p = refCache.project(projectNo.trim());
        if (p == null) throw BizException.notFound("项目/课程 " + projectNo);
        if (!Boolean.TRUE.equals(p.getEnabled())) throw BizException.badRequest("项目/课程 " + projectNo + " 已停用");
        return p;
    }

    private String resolveSemester(String code) {
        if (code != null && !code.isBlank()) {
            if (!refCache.semesterExists(code.trim())) throw BizException.notFound("学期 " + code);
            return code.trim();
        }
        return refCache.currentSemesterCode();
    }

    private static List<OutboundPlanner.ReqLine> toReqLines(OutboundReq req) {
        return req.getLines().stream().map(l -> new OutboundPlanner.ReqLine(l.getItemId(), l.getBatchId(), l.getQty())).toList();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
