package com.caizhitong.module.report;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.module.report.ReportExportService.Format;
import com.caizhitong.module.report.dto.FundRow;
import com.caizhitong.module.report.dto.ReportQuery;
import com.caizhitong.module.report.dto.SummaryRow;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** §18 报表导出(xlsx/pdf) 与 JSON 预览。 */
@Tag(name = "报表导出")
@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class ReportController {
    private final ReportQueryService query;
    private final ReportExportService export;

    @Operation(summary = "学期耗材汇总表")
    @GetMapping("/semester-summary")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "REPORT", action = "EXPORT")
    public void semesterSummary(ReportQuery q, HttpServletResponse res) throws IOException {
        Format f = Format.of(q.getFormat());
        try (OutputStream out = begin(res, "学期耗材汇总表" + suffix(q.getSemesterCode()), f)) {
            export.semesterSummary(q, f, operator(), out);
        }
    }

    @Operation(summary = "经费对应表(汇总 + 明细)")
    @GetMapping("/fund-mapping")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "REPORT", action = "EXPORT")
    public void fundMapping(ReportQuery q, HttpServletResponse res) throws IOException {
        Format f = Format.of(q.getFormat());
        try (OutputStream out = begin(res, "经费对应表" + suffix(q.getSemesterCode()), f)) {
            export.fundMapping(q, f, operator(), out);
        }
    }

    @Operation(summary = "个人领用明细(学生仅本人)")
    @GetMapping("/personal")
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "REPORT", action = "EXPORT")
    public void personal(ReportQuery q, HttpServletResponse res) throws IOException {
        LoginUser u = SecurityUtils.currentUser();
        // 学生只能导出自己的; 其他角色可指定 userId, 缺省为本人
        if (u.role() == Role.STUDENT || q.getUserId() == null) q.setUserId(u.id());
        Format f = Format.of(q.getFormat());
        try (OutputStream out = begin(res, "个人领用明细-" + query.userName(q.getUserId()), f)) {
            export.personal(q, f, operator(), out);
        }
    }

    @Operation(summary = "当前库存台账")
    @GetMapping("/inventory")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "REPORT", action = "EXPORT")
    public void inventory(@RequestParam(required = false) Long categoryId,
                          @RequestParam(defaultValue = "xlsx") String format, HttpServletResponse res) throws IOException {
        Format f = Format.of(format);
        try (OutputStream out = begin(res, "库存台账", f)) {
            export.inventory(categoryId, f, operator(), out);
        }
    }

    @Operation(summary = "学期耗材汇总 JSON 预览")
    @GetMapping("/preview/semester-summary")
    @PreAuthorize("hasRole('TEACHER')")
    public R<List<SummaryRow>> previewSummary(ReportQuery q) {
        return R.ok(query.semesterSummary(q));
    }

    @Operation(summary = "经费对应表 JSON 预览")
    @GetMapping("/preview/fund-mapping")
    @PreAuthorize("hasRole('TEACHER')")
    public R<List<FundRow>> previewFund(ReportQuery q) {
        return R.ok(query.fundMapping(q));
    }

    private static OutputStream begin(HttpServletResponse res, String name, Format f) throws IOException {
        String file = name + "-" + LocalDate.now(ReportQueryService.ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "." + f.ext();
        WebUtils.setDownloadHeader(res, file, f.contentType());
        return res.getOutputStream();
    }

    private static String suffix(String s) {
        return s == null || s.isBlank() ? "" : "-" + s;
    }

    private static String operator() {
        return SecurityUtils.currentUserOptional().map(LoginUser::name).orElse("");
    }
}
