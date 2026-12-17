package com.caizhitong.module.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.domain.mapper.SysUserMapper;
import com.caizhitong.domain.vo.ImportResult;
import com.caizhitong.module.system.support.ExcelSheet;
import com.caizhitong.module.system.support.SqlLike;
import com.caizhitong.module.user.dto.UserDtos.UserCreateReq;
import com.caizhitong.module.user.dto.UserDtos.UserOption;
import com.caizhitong.module.user.dto.UserDtos.UserQuery;
import com.caizhitong.module.user.dto.UserDtos.UserUpdateReq;
import com.caizhitong.module.user.dto.UserVO;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** 用户管理服务(仅 ADMIN 调用, options 除外)。 */
@Service
@RequiredArgsConstructor
public class UserService {
    private static final Pattern USERNAME = Pattern.compile(com.caizhitong.module.user.dto.UserDtos.USERNAME_REGEX);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenVersionService tokenVersionService;
    private final JdbcTemplate jdbc;

    /** 批量导入时未填写"初始密码"列的用户使用的默认初始密码(需满足强度策略)。 */
    @Value("${czt.user.import-default-password:Czt@123456}")
    private String importDefaultPassword;

    // ------------------------------------------------------------------ 查询

    public PageResult<UserVO> page(UserQuery q) {
        LambdaQueryWrapper<SysUser> w = Wrappers.lambdaQuery();
        String like = SqlLike.contains(q.getKeyword());
        if (like != null) {
            w.and(x -> x.apply("username ILIKE {0}", like).or().apply("name ILIKE {0}", like)
                    .or().apply("student_no ILIKE {0}", like).or().apply("dept ILIKE {0}", like)
                    .or().apply("phone ILIKE {0}", like));
        }
        w.eq(q.getRole() != null, SysUser::getRole, q.getRole())
                .eq(q.getEnabled() != null, SysUser::getEnabled, q.getEnabled())
                .orderByDesc(SysUser::getId);
        Page<SysUser> p = userMapper.selectPage(q.toPage(), w);
        return PageResult.of(p, UserVO::from);
    }

    public UserVO get(Long id) {
        return UserVO.from(load(id));
    }

    public List<UserOption> options(String role, String keyword) {
        LambdaQueryWrapper<SysUser> w = Wrappers.lambdaQuery();
        if (role != null && !role.isBlank()) {
            w.in(SysUser::getRole, List.of(role.split(",")).stream().map(String::trim).toList());
        }
        String like = SqlLike.contains(keyword);
        if (like != null) {
            w.and(x -> x.apply("username ILIKE {0}", like).or().apply("name ILIKE {0}", like)
                    .or().apply("student_no ILIKE {0}", like));
        }
        w.eq(SysUser::getEnabled, true).ne(SysUser::getRole, Role.GUEST.name())
                .select(SysUser::getId, SysUser::getName, SysUser::getUsername, SysUser::getRole)
                .orderByAsc(SysUser::getName).last("LIMIT 50");
        return userMapper.selectList(w).stream()
                .map(u -> new UserOption(u.getId(), u.getName(), u.getUsername(), u.getRole())).toList();
    }

    // ------------------------------------------------------------------ 写操作

    @Transactional
    public UserVO create(UserCreateReq req) {
        PasswordPolicy.check(req.password());
        ensureUsernameFree(req.username());
        SysUser u = new SysUser();
        u.setUsername(req.username().trim());
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        u.setName(req.name().trim());
        u.setRole(req.role());
        u.setEmail(blankToNull(req.email()));
        u.setPhone(blankToNull(req.phone()));
        u.setDept(blankToNull(req.dept()));
        u.setStudentNo(blankToNull(req.studentNo()));
        u.setMonthlyQuota(req.monthlyQuota());
        u.setNoviceMode(true);
        u.setEnabled(true);
        u.setTokenVersion(0);
        try {
            userMapper.insert(u);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "用户名已存在: " + req.username());
        }
        return UserVO.from(userMapper.selectById(u.getId()));
    }

    @Transactional
    public UserVO update(Long id, UserUpdateReq req, LoginUser operator) {
        SysUser u = load(id);
        boolean self = Objects.equals(id, operator.id());
        boolean roleChanged = req.role() != null && !req.role().equals(u.getRole());
        boolean disabling = Boolean.FALSE.equals(req.enabled()) && Boolean.TRUE.equals(u.getEnabled());
        boolean enabledChanged = req.enabled() != null && !req.enabled().equals(u.getEnabled());
        if (self && disabling) throw new BizException(ErrorCode.FORBIDDEN, "不能禁用自己的账号");
        if (self && roleChanged) throw new BizException(ErrorCode.FORBIDDEN, "不能修改自己的角色");
        if ((roleChanged || disabling) && Role.ADMIN.name().equals(u.getRole())) {
            ensureNotLastAdmin(u.getId());
        }
        var w = Wrappers.<SysUser>lambdaUpdate().eq(SysUser::getId, id);
        if (req.name() != null) w.set(SysUser::getName, req.name().trim());
        if (req.role() != null) w.set(SysUser::getRole, req.role());
        if (req.email() != null) w.set(SysUser::getEmail, blankToNull(req.email()));
        if (req.phone() != null) w.set(SysUser::getPhone, blankToNull(req.phone()));
        if (req.dept() != null) w.set(SysUser::getDept, blankToNull(req.dept()));
        if (req.studentNo() != null) w.set(SysUser::getStudentNo, blankToNull(req.studentNo()));
        if (req.monthlyQuota() != null) w.set(SysUser::getMonthlyQuota, req.monthlyQuota());
        if (req.enabled() != null) w.set(SysUser::getEnabled, req.enabled());
        userMapper.update(null, w);
        // 角色变化/禁用/启用: 旧 token 中的角色或状态已过期, 强制重新登录
        if (roleChanged || enabledChanged) {
            tokenVersionService.bump(id);
        }
        return UserVO.from(userMapper.selectById(id));
    }

    @Transactional
    public void resetPassword(Long id, String newPassword) {
        load(id);
        PasswordPolicy.check(newPassword);
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .set(SysUser::getPasswordHash, passwordEncoder.encode(newPassword)).eq(SysUser::getId, id));
        tokenVersionService.bump(id);
    }

    @Transactional
    public void delete(Long id, LoginUser operator) {
        if (Objects.equals(id, operator.id())) {
            throw new BizException(ErrorCode.FORBIDDEN, "不能删除自己的账号");
        }
        SysUser u = load(id);
        if (Role.ADMIN.name().equals(u.getRole())) ensureNotLastAdmin(id);
        tokenVersionService.bump(id);
        userMapper.deleteById(id);
    }

    // ------------------------------------------------------------------ 导入

    /**
     * Excel 批量导入。列: 用户名, 姓名, 角色, 邮箱, 手机, 院系, 学号 (+ 可选 初始密码, 月度限额)。
     * 角色可填编码(STUDENT)或中文(学生), 留空默认学生; 未填初始密码使用系统默认初始密码。
     * 逐行校验, 有错误的行跳过并报告行号, 其余行一次性批量写入。
     */
    @Transactional
    public ImportResult importExcel(MultipartFile file) {
        ExcelSheet sheet = ExcelSheet.read(file);
        int cUser = sheet.column(0, "用户名", "username", "账号");
        int cName = sheet.column(1, "姓名", "name");
        int cRole = sheet.column(2, "角色", "role");
        int cEmail = sheet.column(3, "邮箱", "email");
        int cPhone = sheet.column(4, "手机", "手机号", "phone", "电话");
        int cDept = sheet.column(5, "院系", "dept", "部门");
        int cStuNo = sheet.column(6, "学号", "studentNo", "工号");
        int cPwd = sheet.column(-1, "初始密码", "密码", "password");
        int cQuota = sheet.column(-1, "月度限额", "monthlyQuota");

        List<ImportResult.RowError> errors = new ArrayList<>();
        if (sheet.rows().isEmpty()) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "文件中没有数据行");
        }
        // 一次查询已存在的用户名(不区分大小写比较), 避免逐行查库
        Set<String> names = new HashSet<>();
        sheet.rows().forEach(r -> {
            String n = r.get(cUser);
            if (n != null) names.add(n.toLowerCase(Locale.ROOT));
        });
        Set<String> existing = new HashSet<>();
        if (!names.isEmpty()) {
            existing.addAll(jdbc.queryForList(
                    "SELECT lower(username) FROM sys_user WHERE deleted = 0 AND lower(username) = ANY(?)",
                    String.class, (Object) names.toArray(String[]::new)));
        }
        String defaultHash = null;
        Map<String, Integer> seen = new HashMap<>();
        List<Object[]> batch = new ArrayList<>();
        for (ExcelSheet.Row r : sheet.rows()) {
            String username = r.get(cUser);
            String name = r.get(cName);
            String roleText = r.get(cRole);
            String email = r.get(cEmail);
            String pwd = r.get(cPwd);
            String quotaText = r.get(cQuota);
            List<String> msgs = new ArrayList<>();
            if (username == null) msgs.add("用户名不能为空");
            else if (!USERNAME.matcher(username).matches()) msgs.add("用户名格式错误(3~64 位字母/数字/._@-)");
            else {
                String key = username.toLowerCase(Locale.ROOT);
                if (existing.contains(key)) msgs.add("用户名已存在: " + username);
                else if (seen.containsKey(key)) msgs.add("用户名与第 " + seen.get(key) + " 行重复: " + username);
                else seen.put(key, r.rowNum());
            }
            if (name == null) msgs.add("姓名不能为空");
            else if (name.length() > 64) msgs.add("姓名过长");
            Role role = parseRole(roleText);
            if (role == null) msgs.add("角色无效: " + roleText);
            if (email != null && (!EMAIL.matcher(email).matches() || email.length() > 128)) msgs.add("邮箱格式错误: " + email);
            if (pwd != null && !PasswordPolicy.isStrong(pwd)) msgs.add("初始密码强度不足: " + PasswordPolicy.MESSAGE);
            BigDecimal quota = null;
            if (quotaText != null) {
                try {
                    quota = new BigDecimal(quotaText);
                    if (quota.signum() < 0) msgs.add("月度限额不能为负");
                } catch (NumberFormatException e) {
                    msgs.add("月度限额不是数字: " + quotaText);
                }
            }
            String phone = r.get(cPhone);
            String dept = r.get(cDept);
            String stuNo = r.get(cStuNo);
            if (phone != null && phone.length() > 32) msgs.add("手机号过长");
            if (dept != null && dept.length() > 128) msgs.add("院系过长");
            if (stuNo != null && stuNo.length() > 32) msgs.add("学号过长");
            if (!msgs.isEmpty()) {
                errors.add(new ImportResult.RowError(r.rowNum(), String.join("; ", msgs)));
                continue;
            }
            String hash;
            if (pwd != null) {
                hash = passwordEncoder.encode(pwd);
            } else {
                // 默认初始密码只计算一次 BCrypt, 避免大批量导入时 CPU 耗时线性放大
                if (defaultHash == null) defaultHash = passwordEncoder.encode(importDefaultPassword);
                hash = defaultHash;
            }
            batch.add(new Object[]{username, hash, name, role.name(), email, phone, dept, stuNo, quota});
        }
        if (!batch.isEmpty()) {
            try {
                jdbc.batchUpdate("""
                        INSERT INTO sys_user (username, password_hash, name, role, email, phone, dept, student_no,
                                              monthly_quota, novice_mode, enabled)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, TRUE)
                        """, batch);
            } catch (DuplicateKeyException e) {
                // 校验与写入之间被并发插入了同名用户
                throw new BizException(ErrorCode.DUPLICATE, "导入期间存在同名用户被创建, 请重新导入");
            }
        }
        return ImportResult.of(batch.size(), errors);
    }

    /** 解析角色: 编码或中文标签, 空值默认学生; 无法识别返回 null。 */
    static Role parseRole(String text) {
        if (text == null || text.isBlank()) return Role.STUDENT;
        String t = text.trim();
        for (Role r : Role.values()) {
            if (r.name().equalsIgnoreCase(t) || r.label().equals(t)) return r;
        }
        return switch (t) {
            case "教师", "PI", "老师" -> Role.TEACHER;
            case "管理员" -> Role.ADMIN;
            default -> null;
        };
    }

    // ------------------------------------------------------------------ 内部

    private SysUser load(Long id) {
        SysUser u = userMapper.selectById(id);
        if (u == null) throw BizException.notFound("用户");
        return u;
    }

    private void ensureUsernameFree(String username) {
        Long n = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .apply("lower(username) = lower({0})", username.trim()));
        if (n != null && n > 0) throw new BizException(ErrorCode.DUPLICATE, "用户名已存在: " + username);
    }

    /** 系统至少保留一个启用的管理员。 */
    private void ensureNotLastAdmin(Long excludingId) {
        Long n = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRole, Role.ADMIN.name()).eq(SysUser::getEnabled, true)
                .ne(SysUser::getId, excludingId));
        if (n == null || n == 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "系统至少需要保留一个启用的管理员");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
