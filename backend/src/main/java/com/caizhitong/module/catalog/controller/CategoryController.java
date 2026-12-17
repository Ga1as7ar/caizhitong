package com.caizhitong.module.catalog.controller;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryNode;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryReq;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryVO;
import com.caizhitong.module.catalog.service.CategoryService;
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

/** 类目树(docs/API.md §3)。 */
@Tag(name = "类目")
@RestController
@RequestMapping("/api/v1/categories")
@RequiredArgsConstructor
public class CategoryController {
    private final CategoryService categoryService;

    @Operation(summary = "完整类目树(带缓存, itemCount 含子孙类目)")
    @GetMapping("/tree")
    @PreAuthorize("hasRole('GUEST')")
    public R<List<CategoryNode>> tree() {
        return R.ok(categoryService.tree());
    }

    @Operation(summary = "类目详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('GUEST')")
    public R<CategoryVO> get(@PathVariable Long id) {
        return R.ok(categoryService.get(id));
    }

    @Operation(summary = "新建类目(parentId=0 为根)")
    @PostMapping
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "CATEGORY", action = "CREATE")
    public R<CategoryVO> create(@Valid @RequestBody CategoryReq req) {
        return R.ok(categoryService.create(req));
    }

    @Operation(summary = "修改/移动类目(禁止移到自身子树)")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "CATEGORY", action = "UPDATE")
    public R<CategoryVO> update(@PathVariable Long id, @Valid @RequestBody CategoryReq req) {
        return R.ok(categoryService.update(id, req));
    }

    @Operation(summary = "删除类目(有子类目或材料返回 3001)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('LAB_ADMIN')")
    @AuditLog(module = "CATEGORY", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return R.ok();
    }
}
