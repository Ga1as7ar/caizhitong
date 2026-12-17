package com.caizhitong.support;

import com.caizhitong.security.JwtTokenProvider;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 集成测试基类: Testcontainers 启动 PostgreSQL 15(整个 JVM 共享一个容器, 单例模式), Flyway 自动建表。
 * 子类可用 {@link #tokenFor(Role)} 生成任意角色的 JWT(会自动插入对应测试用户)。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:15-alpine")
                    .withDatabaseName("caizhitong").withUsername("czt").withPassword("czt");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected JwtTokenProvider jwt;

    /** 确保存在用户名为 test_{role} 的用户并返回其 Bearer 头值。 */
    protected String tokenFor(Role role) {
        String username = "test_" + role.name().toLowerCase();
        Long id = jdbc.query("SELECT id FROM sys_user WHERE username = ? AND deleted = 0",
                rs -> rs.next() ? rs.getLong(1) : null, username);
        if (id == null) {
            id = jdbc.queryForObject("""
                    INSERT INTO sys_user (username, password_hash, name, role, email, enabled)
                    VALUES (?, '$2a$10$PzScdv87BgNqP0FfSQYRE.sx.p60Ploukx05gvvZMcTk/344SPmpO', ?, ?, ?, TRUE) RETURNING id
                    """, Long.class, username, "测试" + role.label(), role.name(), username + "@test.local");
        }
        Integer tv = jdbc.queryForObject("SELECT token_version FROM sys_user WHERE id = ?", Integer.class, id);
        return "Bearer " + jwt.createAccessToken(new LoginUser(id, username, "测试" + role.label(), role), tv == null ? 0 : tv);
    }

    protected Long userIdOf(Role role) {
        tokenFor(role);
        return jdbc.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class,
                "test_" + role.name().toLowerCase());
    }
}
