package com.caizhitong.module.stock.approval;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.stock.dto.ApprovalReq;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.DocVO;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "领用审批")
@RestController
@RequestMapping("/api/v1/stock")
@RequiredArgsConstructor
public class ApprovalController {
    private final ApprovalService approvalService;
    private final StockQueryService queryService;

    @Operation(summary = "待我审批(TEACHER: 负责项目+无负责人项目; ADMIN: 全部)")
    @GetMapping("/approvals")
    @PreAuthorize("hasRole('TEACHER')")
    public R<PageResult<DocVO>> list(@Valid StockQueries.StatusQuery q) {
        return R.ok(queryService.approvals(q, SecurityUtils.currentUser()));
    }

    @Operation(summary = "审批通过(执行扣减)")
    @PostMapping("/approvals/{docId}/approve")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "STOCK", action = "APPROVE")
    public R<DocDetailVO> approve(@PathVariable Long docId, @Valid @RequestBody(required = false) ApprovalReq req) {
        return R.ok(approvalService.approve(docId, req == null ? null : req.getComment(), SecurityUtils.currentUser()));
    }

    @Operation(summary = "驳回")
    @PostMapping("/approvals/{docId}/reject")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "STOCK", action = "REJECT")
    public R<DocDetailVO> reject(@PathVariable Long docId, @Valid @RequestBody ApprovalReq req) {
        return R.ok(approvalService.reject(docId, req.getComment(), SecurityUtils.currentUser()));
    }

    @Operation(summary = "申请人撤回待审批单")
    @PostMapping("/documents/{docId}/cancel")
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "STOCK", action = "CANCEL")
    public R<DocDetailVO> cancel(@PathVariable Long docId) {
        return R.ok(approvalService.cancel(docId, SecurityUtils.currentUser()));
    }
}
