package com.caizhitong.module.backup;

import com.caizhitong.module.support.ModuleTestBase;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BackupTest extends ModuleTestBase {
    @Autowired
    BackupService service;
    @Autowired
    ObjectMapper om;

    @Test
    void jdbcFallbackZipAndDownload() throws Exception {
        service.pgDumpEnabled = false;
        try {
            String admin = tokenFor(Role.ADMIN);
            JsonNode rec = om.readTree(mvc.perform(post("/api/v1/backups/run").header("Authorization", admin))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
            assertThat(rec.path("status").asText()).isEqualTo("SUCCESS");
            assertThat(rec.path("fileName").asText()).endsWith(".zip");
            assertThat(rec.path("message").asText()).contains("JDBC COPY");
            long id = rec.path("id").asLong();

            byte[] zip = mvc.perform(get("/api/v1/backups/" + id + "/download").header("Authorization", admin))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertThat(zip.length).isEqualTo(rec.path("sizeBytes").asLong());
            Map<String, String> entries = new HashMap<>();
            try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
                ZipEntry e;
                while ((e = zin.getNextEntry()) != null) {
                    entries.put(e.getName(), new String(zin.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            assertThat(entries).containsKeys("manifest.json", "data/sys_user.csv", "data/stock_transaction.csv", "data/sys_config.csv");
            assertThat(entries.keySet()).noneMatch(k -> k.contains("flyway"));
            assertThat(entries.get("data/sys_user.csv")).startsWith("id,username").contains("admin");
            JsonNode manifest = om.readTree(entries.get("manifest.json"));
            assertThat(manifest.path("format").asText()).isEqualTo("czt-csv-v1");
            long users = jdbc.queryForObject("SELECT count(*) FROM sys_user", Long.class);
            for (JsonNode t : manifest.path("tables")) {
                if ("sys_user".equals(t.path("name").asText())) assertThat(t.path("rows").asLong()).isEqualTo(users);
            }

            mvc.perform(get("/api/v1/backups").header("Authorization", admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].id").value(id));
            mvc.perform(post("/api/v1/backups/run").header("Authorization", tokenFor(Role.LAB_ADMIN))).andExpect(status().isForbidden());
        } finally {
            service.pgDumpEnabled = true;
        }
    }

    @Test
    void cleanupOldFilesOnly() throws Exception {
        Files.createDirectories(service.dir());
        Path old = service.dir().resolve("czt-backup-20200101-000000.zip");
        Path other = service.dir().resolve("keep-me.txt");
        Files.writeString(old, "x");
        Files.writeString(other, "x");
        Files.setLastModifiedTime(old, FileTime.from(Instant.now().minus(Duration.ofDays(400))));
        Files.setLastModifiedTime(other, FileTime.from(Instant.now().minus(Duration.ofDays(400))));
        assertThat(service.cleanup()).isGreaterThanOrEqualTo(1);
        assertThat(Files.exists(old)).isFalse();
        assertThat(Files.exists(other)).isTrue();
        Files.deleteIfExists(other);
    }

    @Test
    void parseJdbcUrl() {
        BackupService.PgConn c = BackupService.parseJdbcUrl("jdbc:postgresql://db.example:5544/czt?sslmode=disable");
        assertThat(c.host()).isEqualTo("db.example");
        assertThat(c.port()).isEqualTo(5544);
        assertThat(c.db()).isEqualTo("czt");
        assertThat(BackupService.parseJdbcUrl("jdbc:postgresql://localhost/caizhitong").port()).isEqualTo(5432);
    }
}
