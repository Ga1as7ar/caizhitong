package com.caizhitong.module.stock.returns;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.ReturnReq;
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

@Tag(name = "归还")
@RestController
@RequestMapping("/api/v1/stock/return")
@RequiredArgsConstructor
public class ReturnController {
    private final ReturnService returnService;

    @Operation(summary = "归还(支持部分归还, 可带 Idempotency-Key)")
    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "STOCK", action = "RETURN")
    public R<DocDetailVO> submit(@Valid @RequestBody ReturnReq req,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return R.ok(returnService.submit(req, idempotencyKey, SecurityUtils.currentUser()));
    }
}
