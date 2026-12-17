package com.caizhitong.module.project.controller;

import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.project.dto.ProjectDtos.SemesterReq;
import com.caizhitong.module.project.dto.ProjectDtos.SemesterVO;
import com.caizhitong.module.project.service.SemesterService;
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

/** 学期(docs/API.md §5)。 */
@Tag(name = "学期")
@RestController
@RequestMapping("/api/v1/semesters")
@RequiredArgsConstructor
public class SemesterController {
    private final SemesterService semesterService;

    @Operation(summary = "学期列表(按开始日期倒序)")
    @GetMapping
    @PreAuthorize("hasRole('GUEST')")
    public R<List<SemesterVO>> list() {
        return R.ok(semesterService.list());
    }

    @Operation(summary = "当前学期(is_current 或今天落入区间)")
    @GetMapping("/current")
    @PreAuthorize("hasRole('GUEST')")
    public R<SemesterVO> current() {
        return R.ok(semesterService.current());
    }

    @Operation(summary = "新建学期")
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "SEMESTER", action = "CREATE")
    public R<SemesterVO> create(@Valid @RequestBody SemesterReq req) {
        return R.ok(semesterService.create(req));
    }

    @Operation(summary = "修改学期")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "SEMESTER", action = "UPDATE")
    public R<SemesterVO> update(@PathVariable Long id, @Valid @RequestBody SemesterReq req) {
        return R.ok(semesterService.update(id, req));
    }

    @Operation(summary = "删除学期(已有领用记录不可删)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "SEMESTER", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        semesterService.delete(id);
        return R.ok();
    }
}
