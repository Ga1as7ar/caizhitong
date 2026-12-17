package com.caizhitong.module.catalog.controller;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierOption;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierQuery;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierReq;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierVO;
import com.caizhitong.module.catalog.service.SupplierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 供应商(docs/API.md §5)。 */
@Tag(name = "供应商")
@RestController
@RequestMapping("/api/v1/suppliers")
@RequiredArgsConstructor
public class SupplierController {
    private final SupplierService supplierService;

    @Operation(summary = "供应商分页")
    @GetMapping
    @PreAuthorize("hasRole('STUDENT')")
    public R<PageResult<SupplierVO>> page(@Valid SupplierQuery q) {
        return R.ok(supplierService.page(q));
    }

    @Operation(summary = "供应商下拉选项")
    @GetMapping("/options")
    @PreAuthorize("hasRole('STUDENT')")
    public R<List<SupplierOption>> options() {
        return R.ok(supplierService.options());
    }

    @Operation(summary = "供应商详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public R<SupplierVO> get(@PathVariable Long id) {
        return R.ok(supplierService.get(id));
    }

    @Operation(summary = "新建供应商")
    @PostMapping
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "SUPPLIER", action = "CREATE")
    public R<SupplierVO> create(@Valid @RequestBody SupplierReq req) {
        return R.ok(supplierService.create(req));
    }

    @Operation(summary = "修改供应商")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "SUPPLIER", action = "UPDATE")
    public R<SupplierVO> update(@PathVariable Long id, @Valid @RequestBody SupplierReq req) {
        return R.ok(supplierService.update(id, req));
    }

    @Operation(summary = "删除供应商(逻辑删除)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('PURCHASER')")
    @AuditLog(module = "SUPPLIER", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        supplierService.delete(id);
        return R.ok();
    }
}
