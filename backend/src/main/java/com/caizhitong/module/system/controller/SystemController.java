package com.caizhitong.module.system.controller;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.system.dto.SystemDtos.AuditLogQuery;
import com.caizhitong.module.system.dto.SystemDtos.AuditLogVO;
import com.caizhitong.module.system.dto.SystemDtos.ConfigUpdateReq;
import com.caizhitong.module.system.dto.SystemDtos.SysConfigVO;
import com.caizhitong.module.system.service.SystemService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 审计日志 / 系统配置(docs/API.md §6, ADMIN)。 */
@Tag(name = "系统")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class SystemController {
    private final SystemService systemService;

    @Operation(summary = "审计日志分页")
    @GetMapping("/audit-logs")
    public R<PageResult<AuditLogVO>> auditLogs(@Valid AuditLogQuery q) {
        return R.ok(systemService.auditLogs(q));
    }

    @Operation(summary = "系统配置列表")
    @GetMapping("/system/configs")
    public R<List<SysConfigVO>> configs() {
        return R.ok(systemService.configs());
    }

    @Operation(summary = "修改系统配置(key 必须存在, 值按类型校验)")
    @PutMapping("/system/configs/{key:.+}")
    @AuditLog(module = "SYSTEM", action = "UPDATE_CONFIG")
    public R<SysConfigVO> updateConfig(@PathVariable String key, @Valid @RequestBody ConfigUpdateReq req) {
        return R.ok(systemService.updateConfig(key, req.value()));
    }
}
