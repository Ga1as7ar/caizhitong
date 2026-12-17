package com.caizhitong.module.backup;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.BackupRecord;
import com.caizhitong.domain.mapper.BackupRecordMapper;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 全量备份:
 * <ol>
 *   <li>PATH 中存在 pg_dump 时调用 pg_dump(自定义格式 -Fc, 可用 pg_restore 恢复), 密码经 PGPASSWORD 环境变量传入;</li>
 *   <li>否则 JDBC 回退: 对 public 下所有业务表执行 {@code COPY table TO STDOUT WITH CSV HEADER}, 打包 zip(含 manifest.json 与表结构说明)。</li>
 * </ol>
 * 结果写 backup_record; 超过 retain-days 的备份文件自动清理。同一时间只允许一个备份任务。
 */
@Slf4j
@Service
public class BackupService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    static final Pattern FILE_NAME = Pattern.compile("^czt-backup-\\d{8}-\\d{6}(-\\d+)?\\.(dump|zip)$");
    static final long PG_DUMP_TIMEOUT_MIN = 60;

    private final BackupRecordMapper mapper;
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final Path dir;
    private final int retainDays;
    private final String url;
    private final String username;
    private final String password;
    private final ReentrantLock lock = new ReentrantLock();
    /** 测试可关闭 pg_dump 探测以强制走 JDBC 回退。 */
    volatile boolean pgDumpEnabled = true;

    public BackupService(BackupRecordMapper mapper, JdbcTemplate jdbc, DataSource dataSource,
                         @Value("${czt.backup.dir:./backups}") String dir,
                         @Value("${czt.backup.retain-days:30}") int retainDays,
                         @Value("${spring.datasource.url}") String url,
                         @Value("${spring.datasource.username:}") String username,
                         @Value("${spring.datasource.password:}") String password) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.dir = Path.of(dir).toAbsolutePath().normalize();
        this.retainDays = retainDays;
        this.url = url;
        this.username = username;
        this.password = password;
    }

    public Path dir() {
        return dir;
    }

    public PageResult<BackupRecord> page(long page, long size) {
        long p = Math.max(1, page), s = Math.min(500, Math.max(1, size));
        Long total = jdbc.queryForObject("SELECT count(*) FROM backup_record", Long.class);
        List<BackupRecord> rows = jdbc.query("SELECT * FROM backup_record ORDER BY started_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, n) -> {
                    BackupRecord r = new BackupRecord();
                    r.setId(rs.getLong("id"));
                    r.setFileName(rs.getString("file_name"));
                    r.setSizeBytes(rs.getObject("size_bytes", Long.class));
                    r.setStatus(rs.getString("status"));
                    r.setMessage(rs.getString("message"));
                    r.setStartedAt(odt(rs.getTimestamp("started_at")));
                    r.setFinishedAt(odt(rs.getTimestamp("finished_at")));
                    return r;
                }, s, (p - 1) * s);
        return PageResult.of(rows, total == null ? 0 : total, p, s);
    }

    /** 执行一次全量备份(同步), 返回备份记录。 */
    public BackupRecord run() {
        if (!lock.tryLock()) throw new BizException(ErrorCode.CONFLICT, "已有备份任务正在执行, 请稍后再试");
        try {
            OffsetDateTime start = OffsetDateTime.now(ZONE);
            BackupRecord rec = new BackupRecord();
            rec.setStartedAt(start);
            rec.setStatus("RUNNING");
            boolean usePgDump = pgDumpEnabled && pgDumpAvailable();
            String base = "czt-backup-" + start.format(TS);
            String name = base + (usePgDump ? ".dump" : ".zip");
            int n = 1;
            while (Files.exists(dir.resolve(name))) name = base + "-" + (n++) + (usePgDump ? ".dump" : ".zip");
            rec.setFileName(name);
            Path target = dir.resolve(name);
            try {
                Files.createDirectories(dir);
                String msg = usePgDump ? pgDump(target) : jdbcCopy(target);
                rec.setStatus("SUCCESS");
                rec.setSizeBytes(Files.size(target));
                rec.setMessage(msg);
            } catch (Exception e) {
                log.error("备份失败", e);
                rec.setStatus("FAILED");
                String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                rec.setMessage(m.length() > 500 ? m.substring(0, 500) : m);
                try {
                    Files.deleteIfExists(target);
                } catch (IOException ignore) {
                    // 忽略
                }
            }
            rec.setFinishedAt(OffsetDateTime.now(ZONE));
            mapper.insert(rec);
            cleanup();
            log.info("备份完成: {} {} {}B", rec.getStatus(), rec.getFileName(), rec.getSizeBytes());
            return rec;
        } finally {
            lock.unlock();
        }
    }

    // ------------------------------------------------------------------ pg_dump
    static boolean pgDumpAvailable() {
        String path = System.getenv("PATH");
        if (path == null) return false;
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win") ? "pg_dump.exe" : "pg_dump";
        for (String p : path.split(File.pathSeparator)) {
            if (!p.isBlank() && Files.isExecutable(Path.of(p, exe))) return true;
        }
        return false;
    }

    /** 从 jdbc:postgresql://host:port/db?params 解析连接信息。 */
    record PgConn(String host, int port, String db) {
    }

    static PgConn parseJdbcUrl(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:postgresql://")) {
            throw new IllegalArgumentException("不支持的数据源 URL: " + jdbcUrl);
        }
        URI u = URI.create(jdbcUrl.substring(5));
        String host = u.getHost() == null ? "localhost" : u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : 5432;
        String db = u.getPath() == null ? "" : u.getPath().replaceFirst("^/", "");
        return new PgConn(host, port, db);
    }

    private String pgDump(Path target) throws IOException, InterruptedException {
        PgConn c = parseJdbcUrl(url);
        ProcessBuilder pb = new ProcessBuilder("pg_dump", "-h", c.host(), "-p", String.valueOf(c.port()),
                "-U", username, "-d", c.db(), "-Fc", "--no-owner", "-f", target.toString());
        pb.environment().put("PGPASSWORD", password == null ? "" : password);
        pb.redirectErrorStream(true);
        Path log = Files.createTempFile("czt-pgdump-", ".log");
        pb.redirectOutput(log.toFile());
        try {
            Process p = pb.start();
            if (!p.waitFor(PG_DUMP_TIMEOUT_MIN, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IOException("pg_dump 超时(" + PG_DUMP_TIMEOUT_MIN + " 分钟)");
            }
            if (p.exitValue() != 0) {
                String out = Files.readString(log, StandardCharsets.UTF_8);
                throw new IOException("pg_dump 退出码 " + p.exitValue() + ": " + out.strip());
            }
            return "pg_dump 自定义格式(pg_restore 恢复)";
        } finally {
            Files.deleteIfExists(log);
        }
    }

    // ------------------------------------------------------------------ JDBC COPY 回退
    private String jdbcCopy(Path target) throws Exception {
        List<String> tables = jdbc.queryForList("""
                SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                ORDER BY tablename
                """, String.class);
        Map<String, Long> rows = new LinkedHashMap<>();
        Path tmp = Files.createTempFile(dir, ".backup-", ".tmp");
        try (Connection conn = dataSource.getConnection();
             OutputStream fos = Files.newOutputStream(tmp);
             ZipOutputStream zip = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
            // REPEATABLE READ 只读事务: 所有表处于同一快照, 保证一致性
            boolean ac = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (var st = conn.createStatement()) {
                st.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY");
            }
            try {
                CopyManager cm = conn.unwrap(PGConnection.class).getCopyAPI();
                for (String t : tables) {
                    zip.putNextEntry(new ZipEntry("data/" + t + ".csv"));
                    OutputStream nonClosing = new OutputStream() {
                        @Override
                        public void write(int b) throws IOException {
                            zip.write(b);
                        }

                        @Override
                        public void write(byte[] b, int off, int len) throws IOException {
                            zip.write(b, off, len);
                        }
                    };
                    long n = cm.copyOut("COPY public.\"" + t.replace("\"", "\"\"") + "\" TO STDOUT WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')", nonClosing);
                    rows.put(t, n);
                    zip.closeEntry();
                }
                conn.commit();
            } finally {
                conn.setAutoCommit(ac);
            }
            Integer flyway = jdbc.query("SELECT max(installed_rank) FROM flyway_schema_history", rs -> rs.next() ? rs.getInt(1) : 0);
            String schemaVersion = jdbc.query("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1",
                    rs -> rs.next() ? rs.getString(1) : "");
            StringBuilder m = new StringBuilder("{\n  \"format\": \"czt-csv-v1\",\n");
            m.append("  \"createdAt\": \"").append(OffsetDateTime.now(ZONE)).append("\",\n");
            m.append("  \"schemaVersion\": \"").append(schemaVersion).append("\",\n");
            m.append("  \"flywayRank\": ").append(flyway).append(",\n");
            m.append("  \"restore\": \"按 Flyway 迁移建表后, 依外键顺序执行 COPY <table> FROM '<csv>' WITH (FORMAT csv, HEADER true)\",\n");
            m.append("  \"tables\": [\n");
            int i = 0;
            for (Map.Entry<String, Long> e : rows.entrySet()) {
                m.append("    {\"name\": \"").append(e.getKey()).append("\", \"file\": \"data/").append(e.getKey())
                        .append(".csv\", \"rows\": ").append(e.getValue()).append('}').append(++i < rows.size() ? ",\n" : "\n");
            }
            m.append("  ]\n}\n");
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(m.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
        Files.move(tmp, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        long total = rows.values().stream().mapToLong(Long::longValue).sum();
        return "JDBC COPY 回退(CSV zip): " + rows.size() + " 张表, " + total + " 行";
    }

    // ------------------------------------------------------------------ 清理与下载
    /** 删除超过保留天数的备份文件(只处理本模块命名规则的文件)。 */
    public int cleanup() {
        if (retainDays <= 0 || !Files.isDirectory(dir)) return 0;
        Instant cutoff = Instant.now().minus(Duration.ofDays(retainDays));
        List<Path> old = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (!FILE_NAME.matcher(p.getFileName().toString()).matches()) continue;
                FileTime t = Files.getLastModifiedTime(p);
                if (t.toInstant().isBefore(cutoff)) old.add(p);
            }
        } catch (IOException e) {
            log.warn("扫描备份目录失败: {}", dir, e);
            return 0;
        }
        int n = 0;
        for (Path p : old) {
            try {
                Files.deleteIfExists(p);
                n++;
                log.info("清理过期备份: {}", p.getFileName());
            } catch (IOException e) {
                log.warn("删除过期备份失败: {}", p, e);
            }
        }
        return n;
    }

    public Path fileOf(Long id) {
        BackupRecord r = mapper.selectById(id);
        if (r == null) throw BizException.notFound("备份记录");
        if (!"SUCCESS".equals(r.getStatus()) || !FILE_NAME.matcher(r.getFileName()).matches()) {
            throw BizException.notFound("备份文件");
        }
        Path p = dir.resolve(r.getFileName()).normalize();
        if (!p.startsWith(dir) || !Files.isRegularFile(p)) throw BizException.notFound("备份文件(可能已过期清理)");
        return p;
    }

    static OffsetDateTime odt(java.sql.Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(ZONE).toOffsetDateTime();
    }
}
