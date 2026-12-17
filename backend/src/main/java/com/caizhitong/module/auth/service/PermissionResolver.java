package com.caizhitong.module.auth.service;

import com.caizhitong.security.Role;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色 → 前端权限点(菜单/按钮控制)静态映射, 与 docs/API.md §1 permissions 取值及各接口最低角色保持一致。
 * <p>
 * 每个权限点声明"直接授予"的角色, 再按角色层级(ADMIN > LAB_ADMIN/TEACHER/PURCHASER > STUDENT > GUEST)
 * 向上继承: 高级角色自动拥有其下级角色的全部权限点, ADMIN 拥有全部。
 * 注意: 这里只用于前端展示控制, 后端接口仍以 @PreAuthorize 为准。
 */
public final class PermissionResolver {

    /** 权限点 -> 直接授予的角色(声明顺序即输出顺序)。 */
    private static final Map<String, Set<Role>> GRANTS = new LinkedHashMap<>();

    static {
        grant("material:read", Role.GUEST);
        grant("material:write", Role.LAB_ADMIN);
        grant("category:write", Role.LAB_ADMIN);
        grant("stock:inbound", Role.LAB_ADMIN, Role.PURCHASER);
        grant("stock:outbound", Role.STUDENT);
        grant("stock:return", Role.STUDENT);
        grant("stock:scrap", Role.LAB_ADMIN);
        grant("stock:stocktake", Role.LAB_ADMIN);
        grant("stock:approve", Role.TEACHER);
        grant("label:print", Role.LAB_ADMIN);
        grant("report:personal", Role.STUDENT);
        grant("report:course", Role.TEACHER);
        grant("report:all", Role.ADMIN);
        grant("dashboard:view", Role.STUDENT);
        grant("alert:read", Role.LAB_ADMIN, Role.PURCHASER, Role.TEACHER);
        grant("alert:handle", Role.LAB_ADMIN, Role.PURCHASER);
        grant("purchase:read", Role.PURCHASER, Role.TEACHER);
        grant("purchase:write", Role.PURCHASER);
        grant("user:manage", Role.ADMIN);
        grant("system:config", Role.ADMIN);
        grant("audit:read", Role.ADMIN);
        grant("backup:manage", Role.ADMIN);
        grant("project:write", Role.TEACHER);
    }

    /** 角色 -> 其自身及所有下级角色(与 SecurityConfig.roleHierarchy 一致)。 */
    private static final Map<Role, Set<Role>> REACHABLE = new EnumMap<>(Role.class);

    static {
        REACHABLE.put(Role.GUEST, EnumSet.of(Role.GUEST));
        REACHABLE.put(Role.STUDENT, EnumSet.of(Role.STUDENT, Role.GUEST));
        REACHABLE.put(Role.LAB_ADMIN, EnumSet.of(Role.LAB_ADMIN, Role.STUDENT, Role.GUEST));
        REACHABLE.put(Role.TEACHER, EnumSet.of(Role.TEACHER, Role.STUDENT, Role.GUEST));
        REACHABLE.put(Role.PURCHASER, EnumSet.of(Role.PURCHASER, Role.STUDENT, Role.GUEST));
        REACHABLE.put(Role.ADMIN, EnumSet.allOf(Role.class));
    }

    /** 预计算结果(不可变)。 */
    private static final Map<Role, List<String>> CACHE = new EnumMap<>(Role.class);

    static {
        for (Role r : Role.values()) {
            List<String> perms = new ArrayList<>();
            Set<Role> reach = REACHABLE.get(r);
            GRANTS.forEach((perm, roles) -> {
                if (roles.stream().anyMatch(reach::contains)) perms.add(perm);
            });
            CACHE.put(r, Collections.unmodifiableList(perms));
        }
    }

    private PermissionResolver() {
    }

    private static void grant(String perm, Role... roles) {
        GRANTS.put(perm, EnumSet.of(roles[0], roles));
    }

    public static List<String> permissions(Role role) {
        return role == null ? List.of() : CACHE.get(role);
    }

    public static List<String> permissions(String role) {
        try {
            return permissions(Role.valueOf(role));
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** 全部权限点(声明顺序)。 */
    public static List<String> all() {
        return List.copyOf(GRANTS.keySet());
    }
}
