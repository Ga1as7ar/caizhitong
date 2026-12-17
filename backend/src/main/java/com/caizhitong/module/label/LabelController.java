package com.caizhitong.module.label;

import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.util.WebUtils;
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
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

/** §16 标签打印。 */
@Tag(name = "标签打印")
@RestController
@RequestMapping("/api/v1/labels")
@RequiredArgsConstructor
public class LabelController {
    private final LabelService service;

    @Operation(summary = "批次二维码标签 PDF")
    @GetMapping("/batches.pdf")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "LABEL", action = "PRINT")
    public void batchesPdf(@RequestParam String ids, @RequestParam(required = false) String layout,
                           HttpServletResponse res) throws IOException {
        List<Long> idList = parseIds(ids);
        LabelLayout l = LabelLayout.parse(layout);
        byte[] pdf = service.renderPdf(service.findBatches(idList), l);
        write(res, pdf, "批次标签.pdf");
    }

    @Operation(summary = "单个批次二维码 PNG")
    @GetMapping("/batch/{id}.png")
    @PreAuthorize("hasRole('GUEST')")
    public void batchPng(@PathVariable Long id, @RequestParam(defaultValue = "300") int size,
                         HttpServletResponse res) throws IOException {
        byte[] png = service.batchPng(id, size);
        res.setContentType(MediaType.IMAGE_PNG_VALUE);
        res.setHeader("Cache-Control", "private, max-age=3600");
        res.setContentLength(png.length);
        res.getOutputStream().write(png);
    }

    @Operation(summary = "入库单全部批次标签 PDF")
    @GetMapping("/inbound/{docId}.pdf")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "LABEL", action = "PRINT")
    public void inboundPdf(@PathVariable Long docId, @RequestParam(required = false) String layout,
                           HttpServletResponse res) throws IOException {
        List<Long> ids = service.batchIdsOfInbound(docId);
        if (ids.isEmpty()) throw BizException.notFound("入库单批次");
        byte[] pdf = service.renderPdf(service.findBatches(ids), LabelLayout.parse(layout));
        write(res, pdf, "入库标签-" + docId + ".pdf");
    }

    private static void write(HttpServletResponse res, byte[] pdf, String name) throws IOException {
        WebUtils.setDownloadHeader(res, name, MediaType.APPLICATION_PDF_VALUE);
        res.setContentLength(pdf.length);
        res.getOutputStream().write(pdf);
    }

    static List<Long> parseIds(String ids) {
        try {
            return List.copyOf(new LinkedHashSet<>(Arrays.stream(ids.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList()));
        } catch (NumberFormatException e) {
            throw BizException.badRequest("ids 格式错误, 应为逗号分隔的数字");
        }
    }
}
