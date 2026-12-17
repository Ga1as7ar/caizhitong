package com.caizhitong.module.user;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserControllerTest extends ModuleTestSupport {

    private Map<String, Object> createReq(String username, String role) {
        Map<String, Object> m = new HashMap<>();
        m.put("username", username);
        m.put("password", "Passw0rd1");
        m.put("name", "张三" + username);
        m.put("role", role);
        m.put("email", username + "@test.local");
        m.put("monthlyQuota", 800);
        return m;
    }

    @Test
    void crudAndPermissions() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        String u = uniq("cu");
        // 非管理员不能管理用户
        postJson("/api/v1/users", tokenFor(Role.TEACHER), createReq(u, "STUDENT")).andExpect(status().isForbidden());

        JsonNode created = data(postJson("/api/v1/users", admin, createReq(u, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(u))
                .andExpect(jsonPath("$.data.monthlyQuota").value(800))
                .andExpect(jsonPath("$.data.enabled").value(true)));
        long id = created.path("id").asLong();
        assertThat(created.has("passwordHash")).isFalse();
        // 用户名重复(不区分大小写)
        postJson("/api/v1/users", admin, createReq(u.toUpperCase(), "STUDENT"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(1010));
        // 弱密码
        Map<String, Object> weak = createReq(uniq("wk"), "STUDENT");
        weak.put("password", "12345678");
        postJson("/api/v1/users", admin, weak).andExpect(status().isBadRequest());

        getJson("/api/v1/users?keyword=" + u, admin)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(id));
        getJson("/api/v1/users/" + id, admin).andExpect(jsonPath("$.data.name").value("张三" + u));

        putJson("/api/v1/users/" + id, admin, Map.of("name", "李四", "dept", "材料学院"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("李四"))
                .andExpect(jsonPath("$.data.dept").value("材料学院"))
                .andExpect(jsonPath("$.data.role").value("STUDENT"));

        // options: 登录即可
        getJson("/api/v1/users/options?keyword=" + u, tokenFor(Role.STUDENT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].username").value(u));

        deleteReq("/api/v1/users/" + id, admin).andExpect(status().isOk());
        getJson("/api/v1/users/" + id, admin).andExpect(status().isNotFound());
    }

    @Test
    void roleChangeDisableAndResetPasswordInvalidateTokens() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        String u = uniq("tv");
        long id = data(postJson("/api/v1/users", admin, createReq(u, "STUDENT"))).path("id").asLong();

        String t1 = data(postJson("/api/v1/auth/login", null, Map.of("username", u, "password", "Passw0rd1")))
                .path("accessToken").asText();
        getJson("/api/v1/auth/me", t1).andExpect(status().isOk());
        putJson("/api/v1/users/" + id, admin, Map.of("role", "LAB_ADMIN")).andExpect(status().isOk());
        getJson("/api/v1/auth/me", t1).andExpect(status().isUnauthorized());

        String t2 = data(postJson("/api/v1/auth/login", null, Map.of("username", u, "password", "Passw0rd1")))
                .path("accessToken").asText();
        getJson("/api/v1/auth/me", t2).andExpect(jsonPath("$.data.role").value("LAB_ADMIN"));
        putJson("/api/v1/users/" + id + "/reset-password", admin, Map.of("newPassword", "Reset1234"))
                .andExpect(status().isOk());
        getJson("/api/v1/auth/me", t2).andExpect(status().isUnauthorized());

        String t3 = data(postJson("/api/v1/auth/login", null, Map.of("username", u, "password", "Reset1234")))
                .path("accessToken").asText();
        putJson("/api/v1/users/" + id, admin, Map.of("enabled", false)).andExpect(status().isOk());
        getJson("/api/v1/auth/me", t3).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", null, Map.of("username", u, "password", "Reset1234"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(2003));
    }

    @Test
    void cannotDeleteOrDisableSelf() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        Long self = userIdOf(Role.ADMIN);
        deleteReq("/api/v1/users/" + self, admin).andExpect(status().isForbidden());
        putJson("/api/v1/users/" + self, admin, Map.of("enabled", false)).andExpect(status().isForbidden());
        putJson("/api/v1/users/" + self, admin, Map.of("role", "STUDENT")).andExpect(status().isForbidden());
    }

    @Test
    void importUsersFromExcel() throws Exception {
        String admin = tokenFor(Role.ADMIN);
        String existing = uniq("ex");
        postJson("/api/v1/users", admin, createReq(existing, "STUDENT")).andExpect(status().isOk());
        String a = uniq("ia");
        String b = uniq("ib");
        List<List<String>> head = List.of(List.of("用户名"), List.of("姓名"), List.of("角色"), List.of("邮箱"),
                List.of("手机"), List.of("院系"), List.of("学号"));
        List<List<Object>> rows = List.of(
                List.of(a, "导入甲", "学生", a + "@t.local", "13800000000", "材料学院", "2026001"),  // 第 2 行 OK
                List.of(b, "导入乙", "TEACHER", "", "", "", ""),                                    // 第 3 行 OK
                List.of(existing, "重复", "学生", "", "", "", ""),                                  // 第 4 行 已存在
                List.of(a, "表内重复", "学生", "", "", "", ""),                                     // 第 5 行 表内重复
                List.of(uniq("ic"), "", "超人", "bad-mail", "", "", ""));                           // 第 6 行 多个错误
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).sheet("用户").doWrite(rows);

        MockMultipartFile file = new MockMultipartFile("file", "users.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        JsonNode r = data(mvc.perform(multipart("/api/v1/users/import").file(file).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(2))
                .andExpect(jsonPath("$.data.failed").value(3)));
        assertThat(r.path("errors").get(0).path("row").asInt()).isEqualTo(4);
        assertThat(r.path("errors").get(0).path("message").asText()).contains("已存在");
        assertThat(r.path("errors").get(1).path("row").asInt()).isEqualTo(5);
        assertThat(r.path("errors").get(1).path("message").asText()).contains("第 2 行重复");
        assertThat(r.path("errors").get(2).path("row").asInt()).isEqualTo(6);
        assertThat(r.path("errors").get(2).path("message").asText()).contains("姓名不能为空", "角色无效", "邮箱格式错误");

        assertThat(jdbc.queryForObject("SELECT role FROM sys_user WHERE username = ?", String.class, b)).isEqualTo("TEACHER");
        assertThat(jdbc.queryForObject("SELECT student_no FROM sys_user WHERE username = ?", String.class, a)).isEqualTo("2026001");
        // 导入用户可用默认初始密码登录
        postJson("/api/v1/auth/login", null, Map.of("username", a, "password", "Czt@123456")).andExpect(status().isOk());
    }
}
