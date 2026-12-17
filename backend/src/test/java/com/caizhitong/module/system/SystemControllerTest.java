package com.caizhitong.module.system;

import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SystemControllerTest extends ModuleTestSupport {

    @Autowired
    SysConfigService sysConfigService;

    @Test
    void configsReadAndUpdateWithValidation() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        getJson("/api/v1/system/configs", tokenFor(Role.LAB_ADMIN)).andExpect(status().isForbidden());
        getJson("/api/v1/system/configs", admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.configKey == 'stock.expire.warn.days')].valueType").value("NUMBER"));

        putJson("/api/v1/system/configs/stock.expire.warn.days", admin, Map.of("value", "abc"))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/system/configs/alert.wecom.enabled", admin, Map.of("value", "yes"))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/system/configs/not.exist.key", admin, Map.of("value", "1"))
                .andExpect(status().isNotFound());
        putJson("/api/v1/system/configs/stock.expire.warn.days", admin, Map.of("value", "45"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configValue").value("45"));
        assertThat(sysConfigService.getInt(SysConfigService.Keys.EXPIRE_WARN_DAYS, 0)).isEqualTo(45);
        putJson("/api/v1/system/configs/stock.expire.warn.days", admin, Map.of("value", "30")).andExpect(status().isOk());
    }

    @Test
    void auditLogsAreRecordedAndQueryable() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        String name = uniq("审计供应商");
        postJson("/api/v1/suppliers", admin, Map.of("name", name)).andExpect(status().isOk());
        Long adminId = userIdOf(Role.ADMIN);
        // 审计异步落库, 轮询等待
        waitUntil(() -> jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE module = 'SUPPLIER' AND detail::text LIKE ?",
                Long.class, "%" + name + "%") > 0, 5000);
        getJson("/api/v1/audit-logs?module=SUPPLIER&action=CREATE&success=true&userId=" + adminId
                + "&from=2020-01-01&to=2099-12-31&size=5", admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].module").value("SUPPLIER"))
                .andExpect(jsonPath("$.data.records[0].username").value("test_admin"));
        getJson("/api/v1/audit-logs?from=bad", admin).andExpect(status().isBadRequest());
        getJson("/api/v1/audit-logs", tokenFor(Role.TEACHER)).andExpect(status().isForbidden());
    }

    @Test
    void loginAuditDoesNotRecordPassword() throws Exception {
        String u = uniq("au");
        insertUser(u, "STUDENT", HASH_ADMIN123);
        postJson("/api/v1/auth/login", null, Map.of("username", u, "password", "Admin@123")).andExpect(status().isOk());
        waitUntil(() -> jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE module = 'AUTH' AND action = 'LOGIN' AND username = ?", Long.class, u) > 0, 5000);
        Long leaked = jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE detail::text LIKE '%Admin@123%'", Long.class);
        assertThat(leaked).isZero();
    }
}
