package com.caizhitong.module.report.doc;

import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/** §17 单据 PDF。 */
@Tag(name = "单据PDF")
@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
public class DocumentPdfController {
    private final DocumentPdfService service;

    @Operation(summary = "单据 PDF(学生仅本人)")
    @GetMapping("/{docId}/pdf")
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "REPORT", action = "EXPORT")
    public void pdf(@PathVariable Long docId, @RequestParam(defaultValue = "false") boolean inline,
                    HttpServletResponse res) throws IOException {
        DocumentPdfService.Rendered r = service.render(docId, SecurityUtils.currentUser());
        WebUtils.setDownloadHeader(res, r.fileName(), MediaType.APPLICATION_PDF_VALUE);
        if (inline) {
            res.setHeader("Content-Disposition", res.getHeader("Content-Disposition").replaceFirst("^attachment", "inline"));
        }
        res.setContentLength(r.pdf().length);
        res.getOutputStream().write(r.pdf());
    }
}
