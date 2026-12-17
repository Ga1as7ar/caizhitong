package com.caizhitong.module;

import com.caizhitong.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 模块 A 集成测试公共工具: JSON 请求构造、响应解析、唯一前缀。 */
public abstract class ModuleTestSupport extends IntegrationTestBase {

    /** BCrypt("Admin@123"), 与 V1 中 admin 的初始密码一致。 */
    protected static final String HASH_ADMIN123 = "$2a$10$PzScdv87BgNqP0FfSQYRE.sx.p60Ploukx05gvvZMcTk/344SPmpO";

    @Autowired
    protected ObjectMapper om;

    /** 测试间隔离用的唯一短前缀(容器在所有测试类间共享)。 */
    protected static String uniq(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    protected ResultActions getJson(String url, String token) throws Exception {
        return mvc.perform(withAuth(get(url), token));
    }

    protected ResultActions postJson(String url, String token, Object body) throws Exception {
        return mvc.perform(withAuth(post(url), token).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "{}" : om.writeValueAsString(body)));
    }

    protected ResultActions putJson(String url, String token, Object body) throws Exception {
        return mvc.perform(withAuth(put(url), token).contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsString(body)));
    }

    protected ResultActions deleteReq(String url, String token) throws Exception {
        return mvc.perform(withAuth(delete(url), token));
    }

    private static MockHttpServletRequestBuilder withAuth(MockHttpServletRequestBuilder b, String token) {
        return token == null ? b : b.header("Authorization", token.startsWith("Bearer ") ? token : "Bearer " + token);
    }

    /** 解析响应中的 data 节点。 */
    protected JsonNode data(ResultActions ra) throws Exception {
        String body = ra.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return om.readTree(body).path("data");
    }

    /** 轮询等待条件成立(用于异步落库的审计日志), 超时失败。 */
    protected static void waitUntil(java.util.function.BooleanSupplier cond, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("等待条件超时(" + timeoutMs + "ms)");
    }

    /** 插入一个指定密码哈希的用户, 返回 id。 */
    protected Long insertUser(String username, String role, String hash) {
        return jdbc.queryForObject("""
                INSERT INTO sys_user (username, password_hash, name, role, enabled)
                VALUES (?, ?, ?, ?, TRUE) RETURNING id
                """, Long.class, username, hash, "用户" + username, role);
    }
}
