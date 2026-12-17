package com.caizhitong.module.report;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.module.report.excel.ReportTemplateLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 模板与代码分离: 外部目录同名文件优先(热替换), 否则回退 classpath 内置模板。 */
class ReportTemplateLoaderTest {

    @Test
    void externalDirOverridesClasspath(@TempDir Path dir) throws Exception {
        ReportTemplateLoader loader = new ReportTemplateLoader(dir.toString());
        byte[] builtin;
        try (InputStream in = loader.open("fund-mapping.xlsx")) {
            builtin = in.readAllBytes();
        }
        assertThat(builtin.length).isGreaterThan(1000);
        Files.write(dir.resolve("fund-mapping.xlsx"), new byte[]{1, 2, 3});
        try (InputStream in = loader.open("fund-mapping.xlsx")) {
            assertThat(in.readAllBytes()).containsExactly(1, 2, 3);
        }
        assertThatThrownBy(() -> loader.open("../etc/passwd")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> loader.open("not-exist.xlsx")).isInstanceOf(BizException.class);
    }
}
