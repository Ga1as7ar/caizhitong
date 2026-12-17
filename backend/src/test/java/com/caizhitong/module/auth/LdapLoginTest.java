package com.caizhitong.module.auth;

import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.module.auth.ldap.LdapAuthenticator;
import com.caizhitong.module.auth.ldap.LdapAuthenticator.LdapUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** LDAP 开启时的登录流程(目录服务以 Mock 替代)。 */
class LdapLoginTest extends ModuleTestSupport {

    @MockitoBean
    LdapAuthenticator ldap;

    @Test
    void ldapUserAutoCreatedAsStudentAndLocalFallbackWorks() throws Exception {
        String uid = uniq("ld");
        when(ldap.enabled()).thenReturn(true);
        when(ldap.authenticate(anyString(), anyString())).thenReturn(Optional.empty());
        when(ldap.authenticate(eq(uid), eq("ldap-pass1"))).thenReturn(Optional.of(new LdapUser(uid, "王小明", uid + "@school.edu")));

        postJson("/api/v1/auth/login", null, Map.of("username", uid, "password", "ldap-pass1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.user.name").value("王小明"));
        assertThat(jdbc.queryForObject("SELECT ldap_uid FROM sys_user WHERE username = ?", String.class, uid)).isEqualTo(uid);
        assertThat(jdbc.queryForObject("SELECT password_hash IS NULL FROM sys_user WHERE username = ?", Boolean.class, uid)).isTrue();
        // 二次登录复用同一账号
        postJson("/api/v1/auth/login", null, Map.of("username", uid, "password", "ldap-pass1")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sys_user WHERE username = ?", Long.class, uid)).isEqualTo(1);
        // LDAP 密码错误且无本地密码 -> 失败
        postJson("/api/v1/auth/login", null, Map.of("username", uid, "password", "wrong-pass1"))
                .andExpect(status().isUnauthorized());

        // LDAP 中不存在的本地账号(如内置管理员)回退本地 BCrypt 认证
        String local = uniq("lc");
        insertUser(local, "ADMIN", HASH_ADMIN123);
        postJson("/api/v1/auth/login", null, Map.of("username", local, "password", "Admin@123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.role").value("ADMIN"));

        // 目录服务不可用时回退本地认证
        when(ldap.authenticate(eq(local), anyString()))
                .thenThrow(new LdapAuthenticator.LdapUnavailableException("down", null));
        postJson("/api/v1/auth/login", null, Map.of("username", local, "password", "Admin@123")).andExpect(status().isOk());
    }
}
