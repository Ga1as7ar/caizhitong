package com.caizhitong.common.audit;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 审计日志写入: 内存有界队列 + 后台批量落库。
 *
 * <h3>为什么批量</h3>
 * 每个写请求都会产生一条审计。逐条 INSERT 意味着每条一次连接借用 + 一次往返 + 一次 WAL fsync,
 * 高并发下与业务事务争抢连接池和 WAL 写入(压测中 audit_log INSERT 常出现在 WALWrite 等待里)。
 * 改为每 {@code czt.audit.flush-ms}(默认 200ms)或攒满 500 条时, 用一条 JDBC batch(驱动
 * reWriteBatchedInserts 会改写为多值 INSERT)写入, 一次提交。
 *
 * <h3>可靠性取舍</h3>
 * 队列有界(默认 20000), 满了则丢弃并计数告警, 绝不阻塞业务请求; 应用正常关闭时会把剩余记录刷盘。
 * 进程被强杀时最多丢失最近 200ms 的审计记录 —— 对于“操作日志”是可接受的; 业务数据本身
 * (单据/流水, 记录了操作人和时间) 才是"谁、何时、领了多少"的权威来源。
 */
@Slf4j
@Service
public class AuditService {
    private static final int BATCH = 500;
    private static final String SQL = """
            INSERT INTO audit_log (user_id, username, module, action, target, detail, ip, user_agent,
                                   success, error_msg, cost_ms, created_at)
            VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbc;
    private final BlockingQueue<AuditRecord> queue;
    private final AtomicLong dropped = new AtomicLong();

    public AuditService(JdbcTemplate jdbc, @Value("${czt.audit.queue-capacity:20000}") int capacity) {
        this.jdbc = jdbc;
        this.queue = new ArrayBlockingQueue<>(capacity);
    }

    /** 记录审计(非阻塞)。可在业务代码中直接调用。 */
    public void record(AuditRecord r) {
        if (r.getCreatedAt() == null) r.setCreatedAt(OffsetDateTime.now());
        if (!queue.offer(r)) {
            long n = dropped.incrementAndGet();
            if (n % 1000 == 1) {
                log.warn("审计队列已满, 已丢弃 {} 条审计记录(请检查数据库是否可用)", n);
            }
        }
    }

    /** 定时批量落库(fixedDelay: 上一轮完成后再计时, 不会并发执行)。 */
    @Scheduled(fixedDelayString = "${czt.audit.flush-ms:200}")
    public void flush() {
        List<AuditRecord> buf = new ArrayList<>(BATCH);
        while (queue.drainTo(buf, BATCH) > 0) {
            write(buf);
            buf.clear();
        }
    }

    @PreDestroy
    public void shutdown() {
        flush();
    }

    /** 测试/运维用: 待写入数量。 */
    public int pending() {
        return queue.size();
    }

    private void write(List<AuditRecord> rows) {
        try {
            jdbc.batchUpdate(SQL, rows, rows.size(), (ps, r) -> {
                setLong(ps, 1, r.getUserId());
                ps.setString(2, r.getUsername());
                ps.setString(3, r.getModule());
                ps.setString(4, r.getAction());
                ps.setString(5, r.getTarget());
                ps.setString(6, r.getDetail() == null ? null : r.getDetail().toString());
                ps.setString(7, r.getIp());
                ps.setString(8, r.getUserAgent());
                ps.setBoolean(9, r.getSuccess() == null || r.getSuccess());
                ps.setString(10, r.getErrorMsg());
                if (r.getCostMs() == null) ps.setNull(11, Types.INTEGER); else ps.setInt(11, r.getCostMs());
                ps.setTimestamp(12, Timestamp.from(r.getCreatedAt().toInstant()));
            });
        } catch (Exception e) {
            log.warn("批量写审计日志失败, 本批 {} 条已丢弃", rows.size(), e);
        }
    }

    private static void setLong(java.sql.PreparedStatement ps, int i, Long v) throws java.sql.SQLException {
        if (v == null) ps.setNull(i, Types.BIGINT); else ps.setLong(i, v);
    }
}
