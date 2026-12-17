package com.caizhitong.module.report.pdf;

import lombok.extern.slf4j.Slf4j;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;

/**
 * PDF 中文字体提供者。
 * <ul>
 *   <li>优先加载 {@code czt.report.font-path} 指定的 TTF; 否则使用 classpath:fonts/ 下内置字体(霞鹜文楷, SIL OFL 1.1)。</li>
 *   <li>字体文件约 24MB, 只在首次使用时解析一次并缓存 {@link TrueTypeFont} 单例;
 *       每个文档通过 {@code PDType0Font.load(doc, ttf, true)} 子集化嵌入(只嵌入用到的字形, 输出 PDF 体积很小)。</li>
 *   <li>TrueTypeFont 不随文档关闭; 子集化发生在 save 阶段, 为避免并发读取共享字体数据, save 统一走 {@link #save}(加锁)。</li>
 * </ul>
 */
@Slf4j
@Component
public class PdfFontProvider {

    private final String fontPath;
    private final Object lock = new Object();
    private volatile TrueTypeFont ttf;
    private volatile CmapLookup cmap;

    public PdfFontProvider(@Value("${czt.report.font-path:}") String fontPath) {
        this.fontPath = fontPath;
    }

    /** 为文档加载(子集嵌入)中文字体。 */
    public PDFont load(PDDocument doc) throws IOException {
        TrueTypeFont t = ttf();
        synchronized (lock) {
            return PDType0Font.load(doc, t, true);
        }
    }

    /** 保存文档(字体子集化在此发生, 串行化以保证共享 TrueTypeFont 的线程安全)。 */
    public void save(PDDocument doc, OutputStream out) throws IOException {
        synchronized (lock) {
            doc.save(out);
        }
    }

    /** 过滤字体不支持的字符与控制字符, 避免 showText 抛 IllegalArgumentException。 */
    public String safe(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        s.codePoints().forEach(cp -> {
            if (cp == '\t' || cp == '\r' || cp == '\n' || Character.isISOControl(cp)) {
                sb.append(' ');
            } else if (hasGlyph(cp)) {
                sb.appendCodePoint(cp);
            } else {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    /** 码点是否有字形(结果缓存, 字体加载后不变; 避免大报表逐字查询 cmap)。 */
    private final java.util.concurrent.ConcurrentHashMap<Integer, Boolean> glyphCache = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean hasGlyph(int cp) {
        return glyphCache.computeIfAbsent(cp, k -> {
            CmapLookup c = cmapLookup();
            return c == null || c.getGlyphId(k) > 0;
        });
    }

    private CmapLookup cmapLookup() {
        if (cmap == null) {
            try {
                cmap = ttf().getUnicodeCmapLookup(false);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return cmap;
    }

    TrueTypeFont ttf() throws IOException {
        TrueTypeFont t = ttf;
        if (t == null) {
            synchronized (lock) {
                t = ttf;
                if (t == null) {
                    long start = System.currentTimeMillis();
                    File f = resolveFontFile();
                    t = new TTFParser().parse(new RandomAccessReadBufferedFile(f));
                    ttf = t;
                    log.info("PDF 字体已加载: {} ({} ms)", f, System.currentTimeMillis() - start);
                }
            }
        }
        return t;
    }

    private File resolveFontFile() throws IOException {
        if (StringUtils.hasText(fontPath)) {
            File f = new File(fontPath);
            if (f.isFile()) return f;
            log.warn("czt.report.font-path 指定的字体不存在: {}, 回退到内置字体", fontPath);
        }
        Resource[] rs = new PathMatchingResourcePatternResolver().getResources("classpath*:fonts/*.ttf");
        Resource r = Arrays.stream(rs).filter(Resource::exists)
                .min(Comparator.comparing(x -> String.valueOf(x.getFilename())))
                .orElseThrow(() -> new IllegalStateException("未找到 PDF 中文字体: 请配置 czt.report.font-path 或在 classpath:fonts/ 放置 TTF"));
        if (r.isFile()) {
            return r.getFile();
        }
        // 打包为 jar 时字体位于压缩包内, 拷贝到临时文件后再解析(只发生一次)
        Path tmp = Files.createTempFile("czt-font-", ".ttf");
        try (InputStream in = r.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        tmp.toFile().deleteOnExit();
        return tmp.toFile();
    }
}
