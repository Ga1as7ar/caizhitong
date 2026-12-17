package com.caizhitong.module.stock.inbound;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.InboundReq;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@Tag(name = "入库")
@RestController
@RequestMapping("/api/v1/stock/inbound")
@RequiredArgsConstructor
public class InboundController {
    private final InboundService inboundService;
    private final InboundImportService importService;

    @Operation(summary = "入库(每行生成新批次)")
    @PostMapping
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER')")
    @AuditLog(module = "STOCK", action = "INBOUND")
    public R<DocDetailVO> inbound(@Valid @RequestBody InboundReq req) {
        return R.ok(inboundService.inbound(req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "Excel 批量入库(整单校验)")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER')")
    @AuditLog(module = "STOCK", action = "INBOUND_IMPORT")
    public R<DocDetailVO> importXlsx(@RequestParam("file") MultipartFile file) {
        return R.ok(importService.importXlsx(file, SecurityUtils.currentUser()));
    }

    @Operation(summary = "下载入库导入模板")
    @GetMapping("/import-template")
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER')")
    public void template(HttpServletResponse res) throws IOException {
        byte[] bytes = importService.template();
        WebUtils.setDownloadHeader(res, "入库导入模板.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        res.setContentLength(bytes.length);
        res.getOutputStream().write(bytes);
    }
}
