package com.caizhitong.module.stock.scrap;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.ScrapReq;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "报废")
@RestController
@RequestMapping("/api/v1/stock/scrap")
@RequiredArgsConstructor
public class ScrapController {
    private final ScrapService scrapService;

    @Operation(summary = "报废(批次归零时 SCRAPPED)")
    @PostMapping
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "STOCK", action = "SCRAP")
    public R<DocDetailVO> scrap(@Valid @RequestBody ScrapReq req) {
        return R.ok(scrapService.scrap(req, SecurityUtils.currentUser()));
    }
}
