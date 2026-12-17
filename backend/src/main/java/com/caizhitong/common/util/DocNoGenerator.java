package com.caizhitong.common.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 单号/批次号生成器: 基于 doc_sequence 表的 UPSERT 原子递增, 并发安全且跨实例唯一。
 * <pre>
 *   next("IN")  -> IN20261110-00001     (入库单)
 *   next("OUT") -> OUT20261110-00001    (领用单)
 *   batchCode() -> B261110-00001        (批次号, 也是二维码内容的一部分)
 * </pre>
 *
 * <h3>性能: 号段(hi/lo)分配</h3>
 * doc_sequence 的 (prefix, 日期) 行是全局热点: 若每个单号都单独 UPSERT 并提交, 所有并发请求都会在这一行上
 * 串行排队(行锁 + 一次 WAL fsync)。因此每次向数据库原子预留 {@code czt.docno.block-size} 个号(默认 20),
 * 在内存中依次发放, 号段用完再预留。多实例下各自预留不同号段, 仍保证全局唯一;
 * 代价是重启/跨日时未用完的号段会形成空号(单号允许不连续)。block-size=1 即退化为逐号分配。
 */
@Component
public class DocNoGenerator {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter D8 = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter D6 = DateTimeFormatter.ofPattern("yyMMdd");

    private final JdbcTemplate jdbc;
    private final int blockSize;
    private final ConcurrentHashMap<String, Block> blocks = new ConcurrentHashMap<>();

    public DocNoGenerator(JdbcTemplate jdbc, @Value("${czt.docno.block-size:20}") int blockSize) {
        this.jdbc = jdbc;
        this.blockSize = Math.max(1, blockSize);
    }

    /**
     * 内存号段 [next, max]。用 ReentrantLock 而非 synchronized: 持锁期间可能访问数据库,
     * JDK 21 虚拟线程在 synchronized 内阻塞会 pin 住载体线程, 高并发下拖慢所有请求。
     */
    private static final class Block {
        final ReentrantLock lock = new ReentrantLock();
        long next = 1;
        long max = 0;
    }

    public long nextValue(String prefix, LocalDate date) {
        Block b = blocks.computeIfAbsent(prefix + '|' + date, k -> new Block());
        b.lock.lock();
        try {
            if (b.next > b.max) {
                long hi = reserve(prefix, date, blockSize);
                b.max = hi;
                b.next = hi - blockSize + 1;
            }
            return b.next++;
        } finally {
            b.lock.unlock();
        }
    }

    /** 原子预留 n 个号, 返回号段上界(含)。 */
    private long reserve(String prefix, LocalDate date, int n) {
        Long v = jdbc.queryForObject("""
                INSERT INTO doc_sequence (prefix, seq_date, value) VALUES (?, ?, ?)
                ON CONFLICT (prefix, seq_date) DO UPDATE SET value = doc_sequence.value + EXCLUDED.value
                RETURNING value
                """, Long.class, prefix, date, n);
        if (v == null) throw new IllegalStateException("单号预留失败: " + prefix);
        // 清理非当日的旧号段, 防止 map 无限增长
        if (blocks.size() > 64) {
            String today = "|" + LocalDate.now(ZONE);
            blocks.keySet().removeIf(k -> !k.endsWith(today) && !k.endsWith("|" + LocalDate.EPOCH));
        }
        return v;
    }

    /** 单据号: PREFIX + yyyyMMdd + '-' + 5 位流水 */
    public String next(String prefix) {
        LocalDate today = LocalDate.now(ZONE);
        return prefix + today.format(D8) + "-" + String.format("%05d", nextValue(prefix, today));
    }

    /** 批次号: B + yyMMdd + '-' + 5 位流水 */
    public String batchCode() {
        LocalDate today = LocalDate.now(ZONE);
        return "B" + today.format(D6) + "-" + String.format("%05d", nextValue("B", today));
    }

    /** 物料编码: M + 6 位全局流水 (seq_date 固定 1970-01-01)。物料编码要求连续可读, 不走号段。 */
    public String itemCode() {
        return "M" + String.format("%06d", reserve("M", LocalDate.EPOCH, 1));
    }
}
