package com.caizhitong.module.purchase;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.module.purchase.PurchaseDtos.ContractReq;
import com.caizhitong.module.purchase.PurchaseDtos.FromAlertsReq;
import com.caizhitong.module.purchase.PurchaseDtos.LineVO;
import com.caizhitong.module.purchase.PurchaseDtos.PlanDetailVO;
import com.caizhitong.module.purchase.PurchaseDtos.PlanReq;
import com.caizhitong.module.purchase.PurchaseDtos.PlanVO;
import com.caizhitong.module.purchase.PurchaseDtos.StatusReq;
import com.caizhitong.module.report.excel.ReportTemplateLoader;
import com.caizhitong.module.report.excel.TemplateExcelWriter;
import com.caizhitong.module.report.pdf.PdfSupport;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** §21 采购计划(PURCHASER; 审批流转需 TEACHER, 查看对 TEACHER 开放以便审批)。 */
@Tag(name = "采购计划")
@RestController
@RequestMapping("/api/v1/purchase-plans")
@RequiredArgsConstructor
public class PurchasePlanController {
    static final List<String> EXPORT_FIELDS = List.of("no", "itemCode", "itemName", "spec", "unit", "currentStock",
            "safeStock", "qty", "estPrice", "amount", "remark");

    private final PurchasePlanService service;
    private final ReportTemplateLoader templates;

    @Operation(summary = "分页")
    @GetMapping
    @PreAuthorize("hasAnyRole('PURCHASER','TEACHER')")
    public R<PageResult<PlanVO>> page(@RequestParam(required = false) String status,
                                      @RequestParam(defaultValue = "1") long page,
                                      @RequestParam(defaultValue = "20") long size) {
        return R.ok(service.page(status, page, size));
    }

    @Operation(summary = "详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('PURCHASER','TEACHER')")
    public R<PlanDetailVO> detail(@PathVariable Long id) {
        return R.ok(service.detail(id));
    }

    @Operation(summary = "从预警生成建议采购草稿")
    @PostMapping("/from-alerts")
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "PURCHASE", action = "CREATE")
    public R<PlanDetailVO> fromAlerts(@Valid @RequestBody FromAlertsReq req) {
        return R.ok(service.fromAlerts(req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "新建")
    @PostMapping
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "PURCHASE", action = "CREATE")
    public R<PlanDetailVO> create(@Valid @RequestBody PlanReq req) {
        return R.ok(service.create(req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "修改(仅 DRAFT)")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "PURCHASE", action = "UPDATE")
    public R<PlanDetailVO> update(@PathVariable Long id, @Valid @RequestBody PlanReq req) {
        return R.ok(service.update(id, req));
    }

    @Operation(summary = "状态流转 DRAFT→SUBMITTED→APPROVED(TEACHER)→ORDERED→RECEIVED / CANCELLED")
    @PostMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('PURCHASER','TEACHER')")
    @AuditLog(module = "PURCHASE", action = "STATUS")
    public R<PlanDetailVO> status(@PathVariable Long id, @Valid @RequestBody StatusReq req) {
        return R.ok(service.changeStatus(id, req.status(), SecurityUtils.currentUser()));
    }

    @Operation(summary = "关联已上传合同")
    @PostMapping("/{id}/contract")
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "PURCHASE", action = "CONTRACT")
    public R<PlanDetailVO> contract(@PathVariable Long id, @Valid @RequestBody ContractReq req) {
        return R.ok(service.attachContract(id, req.fileId()));
    }

    @Operation(summary = "导出 xlsx")
    @GetMapping("/{id}/export")
    @PreAuthorize("hasAnyRole('PURCHASER','TEACHER')")
    @AuditLog(module = "PURCHASE", action = "EXPORT")
    public void export(@PathVariable Long id, HttpServletResponse res) throws IOException {
        PlanDetailVO p = service.detail(id);
        WebUtils.setDownloadHeader(res, "采购计划-" + p.planNo() + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        try (InputStream tpl = templates.open("purchase-plan.xlsx");
             OutputStream out = res.getOutputStream();
             TemplateExcelWriter w = new TemplateExcelWriter(tpl, out)) {
            w.fillValues(0, Map.of("title", "采购计划：" + p.title(),
                    "subtitle", "计划号：" + p.planNo() + "    状态：" + statusName(p.status()) + "    供应商：" + PdfSupport.nz(p.supplierName())
                            + "    制单人：" + PdfSupport.nz(p.creatorName()) + "    审批人：" + PdfSupport.nz(p.approverName())
                            + "    制单时间：" + PdfSupport.dateTime(p.createdAt())));
            List<Map<String, Object>> rows = new ArrayList<>();
            int i = 1;
            for (LineVO l : p.lines()) {
                rows.add(TemplateExcelWriter.row(EXPORT_FIELDS, "no", i++, "itemCode", l.itemCode(), "itemName", l.itemName(),
                        "spec", l.spec(), "unit", l.unit(), "currentStock", l.currentStock(), "safeStock", l.safeStock(),
                        "qty", l.qty(), "estPrice", l.estPrice(), "amount", l.amount(), "remark", l.remark()));
            }
            w.append(0, rows);
            w.appendTotal(0, TemplateExcelWriter.row(EXPORT_FIELDS, "itemCode", "合计", "amount", p.totalAmount()));
        } catch (BizException e) {
            throw e;
        }
    }

    static String statusName(String s) {
        return switch (s) {
            case "DRAFT" -> "草稿";
            case "SUBMITTED" -> "已提交";
            case "APPROVED" -> "已审批";
            case "ORDERED" -> "已下单";
            case "RECEIVED" -> "已到货";
            case "CANCELLED" -> "已取消";
            default -> s;
        };
    }
}
