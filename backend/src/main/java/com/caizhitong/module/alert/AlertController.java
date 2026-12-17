package com.caizhitong.module.alert;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** §20 预警。 */
@Tag(name = "预警")
@RestController
@RequestMapping("/api/v1/alerts")
@RequiredArgsConstructor
public class AlertController {
    private final AlertQueryService query;
    private final AlertService alertService;
    private final AlertNotifier notifier;

    @Operation(summary = "预警分页")
    @GetMapping
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER','TEACHER')")
    public R<PageResult<AlertVO>> page(@RequestParam(required = false) String status,
                                       @RequestParam(required = false) String alertType,
                                       @RequestParam(defaultValue = "1") long page,
                                       @RequestParam(defaultValue = "20") long size) {
        return R.ok(query.page(status, alertType, page, size));
    }

    @Operation(summary = "确认(已知悉)")
    @PostMapping("/{id}/ack")
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER')")
    @AuditLog(module = "ALERT", action = "ACK")
    public R<AlertVO> ack(@PathVariable Long id) {
        return R.ok(query.ack(id, SecurityUtils.currentUserId()));
    }

    @Operation(summary = "手动关闭")
    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyRole('LAB_ADMIN','PURCHASER')")
    @AuditLog(module = "ALERT", action = "RESOLVE")
    public R<AlertVO> resolve(@PathVariable Long id) {
        return R.ok(query.resolve(id, SecurityUtils.currentUserId()));
    }

    @Operation(summary = "立即全量扫描(低库存 + 临期 + 过期)")
    @PostMapping("/scan")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "ALERT", action = "SCAN")
    public R<Map<String, Integer>> scan() {
        AlertService.EvaluateResult r = alertService.evaluate(null);
        notifier.notifyPendingAsync();
        return R.ok(Map.of("created", r.created().size(), "resolved", r.resolved()));
    }
}
