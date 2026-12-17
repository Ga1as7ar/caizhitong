package com.caizhitong.module.report.excel;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 报表模板加载: 模板文件与导出代码分离。
 * 查找顺序: ${czt.report.template-dir}/{name}(外部目录, 财务模板变更时直接替换文件, 无需重启/重新打包)
 * → classpath:templates/report/{name}(内置默认模板)。每次导出都重新打开, 因此外部文件替换即时生效(热替换)。
 */
@Slf4j
@Component
public class ReportTemplateLoader {
    public static final String CLASSPATH_DIR = "templates/report/";

    private final String templateDir;

    public ReportTemplateLoader(@Value("${czt.report.template-dir:}") String templateDir) {
        this.templateDir = templateDir;
    }

    public InputStream open(String name) {
        if (name.contains("/") || name.contains("\\") || name.contains("..")) {
            throw BizException.badRequest("非法模板名");
        }
        try {
            if (StringUtils.hasText(templateDir)) {
                Path p = Path.of(templateDir).resolve(name);
                if (Files.isRegularFile(p)) {
                    log.debug("使用外部报表模板: {}", p);
                    return Files.newInputStream(p);
                }
            }
            ClassPathResource r = new ClassPathResource(CLASSPATH_DIR + name);
            if (!r.exists()) {
                throw new BizException(ErrorCode.EXPORT_FAILED, "报表模板不存在: " + name);
            }
            return r.getInputStream();
        } catch (IOException e) {
            throw new BizException(ErrorCode.EXPORT_FAILED, "读取报表模板失败: " + name);
        }
    }
}
