package com.caizhitong.module.user.controller;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.domain.vo.ImportResult;
import com.caizhitong.module.user.dto.UserDtos.ResetPasswordReq;
import com.caizhitong.module.user.dto.UserDtos.UserCreateReq;
import com.caizhitong.module.user.dto.UserDtos.UserOption;
import com.caizhitong.module.user.dto.UserDtos.UserQuery;
import com.caizhitong.module.user.dto.UserDtos.UserUpdateReq;
import com.caizhitong.module.user.dto.UserVO;
import com.caizhitong.module.user.service.UserService;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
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

import java.util.List;

/** 用户管理(docs/API.md §2, ADMIN; options 登录即可)。 */
@Tag(name = "用户管理")
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @Operation(summary = "用户分页")
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public R<PageResult<UserVO>> page(@Valid UserQuery q) {
        return R.ok(userService.page(q));
    }

    /**
     * 契约为"登录即可"; 游客 token 可通过公开接口匿名获取, 为防止用户姓名被匿名枚举, 这里要求至少 STUDENT。
     */
    @Operation(summary = "用户下拉选项(最多 50 条, role 可逗号分隔多个)")
    @GetMapping("/options")
    @PreAuthorize("hasRole('STUDENT')")
    public R<List<UserOption>> options(@RequestParam(required = false) String role,
                                       @RequestParam(required = false) String keyword) {
        return R.ok(userService.options(role, keyword));
    }

    @Operation(summary = "用户详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public R<UserVO> get(@PathVariable Long id) {
        return R.ok(userService.get(id));
    }

    @Operation(summary = "新建用户")
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "USER", action = "CREATE")
    public R<UserVO> create(@Valid @RequestBody UserCreateReq req) {
        return R.ok(userService.create(req));
    }

    @Operation(summary = "修改用户(改角色/禁用会使其 token 失效)")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "USER", action = "UPDATE")
    public R<UserVO> update(@PathVariable Long id, @Valid @RequestBody UserUpdateReq req) {
        return R.ok(userService.update(id, req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "重置密码")
    @PutMapping("/{id}/reset-password")
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "USER", action = "RESET_PASSWORD", recordArgs = false)
    public R<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody ResetPasswordReq req) {
        userService.resetPassword(id, req.newPassword());
        return R.ok();
    }

    @Operation(summary = "删除用户(逻辑删除, 不可删自己)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "USER", action = "DELETE")
    public R<Void> delete(@PathVariable Long id) {
        userService.delete(id, SecurityUtils.currentUser());
        return R.ok();
    }

    @Operation(summary = "Excel 批量导入(用户名,姓名,角色,邮箱,手机,院系,学号)")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @AuditLog(module = "USER", action = "IMPORT")
    public R<ImportResult> importUsers(@RequestPart("file") MultipartFile file) {
        return R.ok(userService.importExcel(file));
    }
}
