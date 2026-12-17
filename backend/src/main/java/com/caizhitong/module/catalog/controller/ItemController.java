package com.caizhitong.module.catalog.controller;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.common.util.QrCodeUtils;
import com.caizhitong.domain.vo.ImportResult;
import com.caizhitong.domain.vo.ItemVO;
import com.caizhitong.domain.vo.ScanCodes;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemDetailVO;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemQuery;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemReq;
import com.caizhitong.module.catalog.service.ItemImportService;
import com.caizhitong.module.catalog.service.ItemService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** 材料(docs/API.md §4)。 */
@Tag(name = "材料")
@RestController
@RequestMapping("/api/v1/items")
@RequiredArgsConstructor
public class ItemController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ItemService itemService;
    private final ItemImportService importService;

    @Operation(summary = "材料分页(categoryId 含子树; keyword 匹配名称/编码/品牌/型号; lowStock=true 仅低库存)")
    @GetMapping
    @PreAuthorize("hasRole('GUEST')")
    public R<PageResult<ItemVO>> page(@Valid ItemQuery q) {
        return R.ok(itemService.page(q));
    }

    @Operation(summary = "下载导入模板")
    @GetMapping("/import-template")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("材料导入模板.xlsx", StandardCharsets.UTF_8).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(importService.template());
    }

    @Operation(summary = "材料详情(含批次列表)")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('GUEST')")
    public R<ItemDetailVO> detail(@PathVariable Long id) {
        return R.ok(itemService.detail(id));
    }

    @Operation(summary = "材料二维码 PNG(内容 CZT:I:<code>)")
    @GetMapping("/{id}/qrcode")
    @PreAuthorize("hasRole('GUEST')")
    public ResponseEntity<byte[]> qrcode(@PathVariable Long id, @RequestParam(defaultValue = "300") int size) {
        byte[] png = QrCodeUtils.png(ScanCodes.forItem(itemService.codeOf(id)), size);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                .body(png);
    }

    @Operation(summary = "新建材料(code 留空自动生成)")
    @PostMapping
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "ITEM", action = "CREATE")
    public R<ItemVO> create(@Valid @RequestBody ItemReq req) {
        return R.ok(itemService.create(req));
    }

    @Operation(summary = "修改材料(不可改库存)")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "ITEM", action = "UPDATE")
    public R<ItemVO> update(@PathVariable Long id, @Valid @RequestBody ItemReq req) {
        return R.ok(itemService.update(id, req));
    }

    @Operation(summary = "删除材料(有库存或事务返回 3002)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "ITEM", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        itemService.delete(id);
        return R.ok();
    }

    @Operation(summary = "Excel 批量导入材料")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "ITEM", action = "IMPORT")
    public R<ImportResult> importItems(@RequestPart("file") MultipartFile file) {
        return R.ok(importService.importExcel(file));
    }
}
