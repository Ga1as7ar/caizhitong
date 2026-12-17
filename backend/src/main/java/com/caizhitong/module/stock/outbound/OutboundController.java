package com.caizhitong.module.stock.outbound;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.OutboundCheckVO;
import com.caizhitong.module.stock.dto.OutboundReq;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "领用")
@RestController
@RequestMapping("/api/v1/stock/outbound")
@RequiredArgsConstructor
public class OutboundController {
    private final OutboundService outboundService;

    @Operation(summary = "领用预检(不落库)")
    @PostMapping("/check")
    @PreAuthorize("hasRole('STUDENT')")
    public R<OutboundCheckVO> check(@Valid @RequestBody OutboundReq req) {
        return R.ok(outboundService.check(req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "提交领用(支持 Idempotency-Key)")
    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "STOCK", action = "OUTBOUND")
    public R<DocDetailVO> submit(@Valid @RequestBody OutboundReq req,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return R.ok(outboundService.submit(req, idempotencyKey, SecurityUtils.currentUser()));
    }
}
