package com.caizhitong.module.file;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.WebUtils;
import com.caizhitong.domain.entity.SysFile;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/** §22 文件。 */
@Tag(name = "文件")
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileController {
    /** 允许浏览器内联预览的类型(Office 文档总是下载)。 */
    private static final Set<String> INLINE_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    private final FileService service;

    @Operation(summary = "上传文件(≤20MB, 白名单 + 魔数校验)")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('STUDENT')")
    @AuditLog(module = "FILE", action = "UPLOAD")
    public R<FileVO> upload(@RequestParam("file") MultipartFile file, @RequestParam String bizType,
                            @RequestParam(required = false) Long bizId) throws IOException {
        return R.ok(FileService.toVO(service.upload(file, bizType, bizId, SecurityUtils.currentUserId())));
    }

    @Operation(summary = "文件信息")
    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public R<FileVO> get(@PathVariable Long id) {
        return R.ok(FileService.toVO(service.get(id)));
    }

    @Operation(summary = "流式下载(?inline=true 预览)")
    @GetMapping("/{id}/download")
    @PreAuthorize("isAuthenticated()")
    public void download(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean inline,
                         HttpServletResponse res) throws IOException {
        SysFile f = service.get(id);
        String ct = f.getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM_VALUE : f.getContentType();
        try (InputStream in = service.open(f)) {
            WebUtils.setDownloadHeader(res, f.getOriginalName(), ct);
            if (inline && INLINE_TYPES.contains(ct)) {
                res.setHeader("Content-Disposition", res.getHeader("Content-Disposition").replaceFirst("^attachment", "inline"));
            }
            res.setHeader("Cache-Control", "private, max-age=600");
            if (f.getSizeBytes() != null) res.setContentLengthLong(f.getSizeBytes());
            in.transferTo(res.getOutputStream());
        }
    }

    @Operation(summary = "删除文件")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "FILE", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }
}
