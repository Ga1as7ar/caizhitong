package com.caizhitong.module.file;

import com.caizhitong.module.support.ModuleTestBase;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FileTest extends ModuleTestBase {
    @Autowired
    FileStorage storage;
    @Autowired
    LocalFileStorage local;
    @Autowired
    ObjectMapper om;

    static byte[] pdfBytes() {
        return "%PDF-1.4\n合同正文\n%%EOF".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void uploadDownloadDeleteWithLocalFallback() throws Exception {
        assertThat(storage).isInstanceOf(LocalFileStorage.class);
        byte[] content = pdfBytes();
        String body = mvc.perform(multipart("/api/v1/files")
                        .file(new MockMultipartFile("file", "采购合同.pdf", "application/octet-stream", content))
                        .param("bizType", "contract").param("bizId", "12")
                        .header("Authorization", tokenFor(Role.STUDENT)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode vo = om.readTree(body).path("data");
        long id = vo.path("id").asLong();
        assertThat(vo.path("originalName").asText()).isEqualTo("采购合同.pdf");
        assertThat(vo.path("contentType").asText()).isEqualTo("application/pdf");
        assertThat(vo.path("bizType").asText()).isEqualTo("CONTRACT");
        assertThat(vo.path("sizeBytes").asLong()).isEqualTo(content.length);
        assertThat(vo.path("url").asText()).isEqualTo("/api/v1/files/" + id + "/download");

        String key = jdbc.queryForObject("SELECT object_key FROM sys_file WHERE id = ?", String.class, id);
        assertThat(key).matches("CONTRACT/\\d{4}/\\d{2}/[0-9a-f]{32}\\.pdf");
        assertThat(jdbc.queryForObject("SELECT bucket FROM sys_file WHERE id = ?", String.class, id)).isEqualTo("local");
        assertThat(jdbc.queryForObject("SELECT sha256 FROM sys_file WHERE id = ?", String.class, id))
                .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
        Path stored = local.root().resolve(key);
        assertThat(Files.readAllBytes(stored)).isEqualTo(content);

        // 下载(?access_token= 方式)
        String token = tokenFor(Role.STUDENT).substring(7);
        byte[] dl = mvc.perform(get("/api/v1/files/" + id + "/download").param("access_token", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(dl).isEqualTo(content);
        mvc.perform(get("/api/v1/files/" + id + "/download").param("inline", "true").param("access_token", token))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")));
        mvc.perform(get("/api/v1/files/" + id).header("Authorization", tokenFor(Role.GUEST)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id));

        mvc.perform(delete("/api/v1/files/" + id).header("Authorization", tokenFor(Role.STUDENT))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/files/" + id).header("Authorization", tokenFor(Role.LAB_ADMIN))).andExpect(status().isOk());
        assertThat(Files.exists(stored)).isFalse();
        mvc.perform(get("/api/v1/files/" + id).header("Authorization", tokenFor(Role.LAB_ADMIN))).andExpect(status().isNotFound());
    }

    @Test
    void rejectsBadTypeAndFakeMagicAndTooLarge() throws Exception {
        String t = tokenFor(Role.STUDENT);
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file", "a.exe", null, new byte[]{'M', 'Z', 0, 0}))
                .param("bizType", "X").header("Authorization", t))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(5002));
        // 扩展名 png 但内容是脚本
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file", "a.png", "image/png", "<?php echo 1;".getBytes()))
                .param("bizType", "ITEM_IMAGE").header("Authorization", t))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(5002));
        byte[] big = new byte[(int) FileService.MAX_SIZE + 1];
        System.arraycopy(pdfBytes(), 0, big, 0, 5);
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file", "big.pdf", null, big))
                .param("bizType", "X").header("Authorization", t))
                .andExpect(jsonPath("$.code").value(5001));
        // xlsx(ZIP 头)可通过
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file", "a.xlsx", null, new byte[]{'P', 'K', 3, 4, 0, 0}))
                .param("bizType", "REPORT").header("Authorization", t))
                .andExpect(status().isOk());
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file", "a.pdf", null, pdfBytes()))
                .param("bizType", "../x").header("Authorization", t))
                .andExpect(status().isBadRequest());
    }
}
