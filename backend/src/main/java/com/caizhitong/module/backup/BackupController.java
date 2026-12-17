package com.caizhitong.module.backup;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.domain.entity.BackupRecord;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** §23 备份(ADMIN)。 */
@Tag(name = "备份")
@RestController
@RequestMapping("/api/v1/backups")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class BackupController {
    private final BackupService service;

    @Operation(summary = "备份记录")
    @GetMapping
    public R<PageResult<BackupRecord>> page(@RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size) {
        return R.ok(service.page(page, size));
    }

    @Operation(summary = "立即执行一次全量备份")
    @PostMapping("/run")
    @AuditLog(module = "SYSTEM", action = "BACKUP")
    public R<BackupRecord> run() {
        return R.ok(service.run());
    }

    @Operation(summary = "下载备份文件")
    @GetMapping("/{id}/download")
    @AuditLog(module = "SYSTEM", action = "BACKUP_DOWNLOAD")
    public void download(@PathVariable Long id, HttpServletResponse res) throws IOException {
        Path p = service.fileOf(id);
        WebUtils.setDownloadHeader(res, p.getFileName().toString(), "application/octet-stream");
        res.setContentLengthLong(Files.size(p));
        Files.copy(p, res.getOutputStream());
    }
}
