package com.caizhitong.module.auth;

import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.module.auth.service.PermissionResolver;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTest extends ModuleTestSupport {

    private Map<String, String> creds(String u, String p) {
        return Map.of("username", u, "password", p);
    }

    @Test
    void loginSuccessReturnsTokenAndUpdatesLastLogin() throws Exception {
        String u = uniq("lg");
        Long id = insertUser(u, "LAB_ADMIN", HASH_ADMIN123);
        JsonNode d = data(postJson("/api/v1/auth/login", null, creds(u, "Admin@123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.expiresIn").value(7200))
                .andExpect(jsonPath("$.data.user.role").value("LAB_ADMIN"))
                .andExpect(jsonPath("$.data.user.roleLabel").value("实验员")));
        assertThat(d.path("user").path("permissions").toString()).contains("stock:inbound", "material:read");
        assertThat(jdbc.queryForObject("SELECT last_login_at IS NOT NULL FROM sys_user WHERE id = ?", Boolean.class, id)).isTrue();

        // token 可用于访问 /auth/me
        getJson("/api/v1/auth/me", d.path("accessToken").asText())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(u))
                .andExpect(jsonPath("$.data.permissions").isArray());
    }

    @Test
    void loginFailureAndLockAfterFiveAttempts() throws Exception {
        String u = uniq("lk");
        insertUser(u, "STUDENT", HASH_ADMIN123);
        for (int i = 1; i <= 4; i++) {
            postJson("/api/v1/auth/login", null, creds(u, "wrong-pass1"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(2002));
        }
        // 第 5 次失败即锁定
        postJson("/api/v1/auth/login", null, creds(u, "wrong-pass1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2005));
        // 锁定期间即使密码正确也拒绝
        postJson("/api/v1/auth/login", null, creds(u, "Admin@123"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2005));
        // 锁定按 用户名+IP: 另一 IP 不受影响
        mvc.perform(post("/api/v1/auth/login").header("X-Forwarded-For", "10.9.8.7")
                        .contentType("application/json").content(om.writeValueAsString(creds(u, "Admin@123"))))
                .andExpect(status().isOk());
    }

    @Test
    void unknownUserAndDisabledUser() throws Exception {
        postJson("/api/v1/auth/login", null, creds(uniq("nouser"), "Admin@123"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(2002));
        String u = uniq("dis");
        Long id = insertUser(u, "STUDENT", HASH_ADMIN123);
        jdbc.update("UPDATE sys_user SET enabled = FALSE WHERE id = ?", id);
        postJson("/api/v1/auth/login", null, creds(u, "Admin@123"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(2003));
        // 参数校验
        postJson("/api/v1/auth/login", null, Map.of("username", "x"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void guestCannotLoginByPasswordButGuestEndpointWorks() throws Exception {
        postJson("/api/v1/auth/login", null, creds("guest", ""))
                .andExpect(status().isBadRequest());
        postJson("/api/v1/auth/login", null, creds("guest", "anything1"))
                .andExpect(status().isUnauthorized());
        JsonNode d = data(postJson("/api/v1/auth/guest", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("GUEST"))
                .andExpect(jsonPath("$.data.user.username").value("guest")));
        String token = d.path("accessToken").asText();
        // 游客可读材料, 不能写
        getJson("/api/v1/items", token).andExpect(status().isOk());
        getJson("/api/v1/categories/tree", token).andExpect(status().isOk());
        postJson("/api/v1/categories", token, Map.of("parentId", 0, "name", uniq("g")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(2004));
        assertThat(d.path("user").path("permissions").toString()).isEqualTo("[\"material:read\"]");
    }

    @Test
    void refreshIssuesNewTokenAndRejectsAccessTokenAsRefresh() throws Exception {
        String u = uniq("rf");
        insertUser(u, "TEACHER", HASH_ADMIN123);
        JsonNode d = data(postJson("/api/v1/auth/login", null, creds(u, "Admin@123")));
        JsonNode r = data(postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", d.path("refreshToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value(u)));
        getJson("/api/v1/auth/me", r.path("accessToken").asText()).andExpect(status().isOk());
        // access token 不能当 refresh token 用
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", d.path("accessToken").asText()))
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", "garbage"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidatesOldAccessAndRefreshTokens() throws Exception {
        String u = uniq("lo");
        insertUser(u, "STUDENT", HASH_ADMIN123);
        JsonNode d = data(postJson("/api/v1/auth/login", null, creds(u, "Admin@123")));
        String access = d.path("accessToken").asText();
        getJson("/api/v1/auth/me", access).andExpect(status().isOk());
        postJson("/api/v1/auth/logout", access, null).andExpect(status().isOk());
        getJson("/api/v1/auth/me", access).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(2001));
        postJson("/api/v1/auth/refresh", null, Map.of("refreshToken", d.path("refreshToken").asText()))
                .andExpect(status().isUnauthorized());
        // 重新登录正常
        postJson("/api/v1/auth/login", null, creds(u, "Admin@123")).andExpect(status().isOk());
    }

    @Test
    void changePasswordChecksStrengthAndInvalidatesTokens() throws Exception {
        String u = uniq("cp");
        insertUser(u, "STUDENT", HASH_ADMIN123);
        String access = data(postJson("/api/v1/auth/login", null, creds(u, "Admin@123"))).path("accessToken").asText();
        putJson("/api/v1/auth/password", access, Map.of("oldPassword", "bad-old-1", "newPassword", "NewPass123"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(2002));
        putJson("/api/v1/auth/password", access, Map.of("oldPassword", "Admin@123", "newPassword", "onlyletters"))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/auth/password", access, Map.of("oldPassword", "Admin@123", "newPassword", "short1"))
                .andExpect(status().isBadRequest());
        JsonNode t = data(putJson("/api/v1/auth/password", access,
                Map.of("oldPassword", "Admin@123", "newPassword", "NewPass123")).andExpect(status().isOk()));
        getJson("/api/v1/auth/me", access).andExpect(status().isUnauthorized());
        getJson("/api/v1/auth/me", t.path("accessToken").asText()).andExpect(status().isOk());
        postJson("/api/v1/auth/login", null, creds(u, "NewPass123")).andExpect(status().isOk());
    }

    @Test
    void preferencesUpdateNoviceMode() throws Exception {
        String token = tokenFor(Role.STUDENT);
        putJson("/api/v1/auth/preferences", token, Map.of("noviceMode", false))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.noviceMode").value(false));
        getJson("/api/v1/auth/me", token).andExpect(jsonPath("$.data.noviceMode").value(false));
        putJson("/api/v1/auth/preferences", token, Map.of("noviceMode", true))
                .andExpect(jsonPath("$.data.noviceMode").value(true));
    }

    @Test
    void permissionResolverFollowsHierarchy() {
        assertThat(PermissionResolver.permissions(Role.GUEST)).containsExactly("material:read");
        assertThat(PermissionResolver.permissions(Role.STUDENT))
                .contains("stock:outbound", "report:personal", "dashboard:view").doesNotContain("stock:inbound");
        assertThat(PermissionResolver.permissions(Role.PURCHASER))
                .contains("stock:inbound", "purchase:write", "alert:handle").doesNotContain("category:write");
        assertThat(PermissionResolver.permissions(Role.TEACHER))
                .contains("stock:approve", "report:course", "project:write", "purchase:read").doesNotContain("user:manage");
        assertThat(PermissionResolver.permissions(Role.ADMIN)).containsExactlyElementsOf(PermissionResolver.all());
        assertThat(PermissionResolver.all()).hasSize(23);
    }
}
