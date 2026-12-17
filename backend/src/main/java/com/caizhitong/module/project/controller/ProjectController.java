package com.caizhitong.module.project.controller;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectOption;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectQuery;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectReq;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectVO;
import com.caizhitong.module.project.service.ProjectService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 项目/课程(docs/API.md §5)。 */
@Tag(name = "项目/课程")
@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectService projectService;

    @Operation(summary = "项目分页(含已领用金额)")
    @GetMapping
    @PreAuthorize("hasRole('STUDENT')")
    public R<PageResult<ProjectVO>> page(@Valid ProjectQuery q) {
        return R.ok(projectService.page(q));
    }

    @Operation(summary = "项目下拉选项(启用的, 最多 50)")
    @GetMapping("/options")
    @PreAuthorize("hasRole('STUDENT')")
    public R<List<ProjectOption>> options(@RequestParam(required = false) String keyword) {
        return R.ok(projectService.options(keyword));
    }

    @Operation(summary = "项目详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public R<ProjectVO> get(@PathVariable Long id) {
        return R.ok(projectService.get(id));
    }

    @Operation(summary = "新建项目")
    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "PROJECT", action = "CREATE")
    public R<ProjectVO> create(@Valid @RequestBody ProjectReq req) {
        return R.ok(projectService.create(req));
    }

    @Operation(summary = "修改项目")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "PROJECT", action = "UPDATE")
    public R<ProjectVO> update(@PathVariable Long id, @Valid @RequestBody ProjectReq req) {
        return R.ok(projectService.update(id, req));
    }

    @Operation(summary = "删除项目(逻辑删除)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    @AuditLog(module = "PROJECT", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        projectService.delete(id);
        return R.ok();
    }
}
