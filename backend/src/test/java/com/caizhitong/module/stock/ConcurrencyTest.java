package com.caizhitong.module.stock;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.module.stock.dto.OutboundReq;
import com.caizhitong.module.stock.outbound.OutboundService;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 并发超卖与死锁测试: 直接调用 Service, 各线程独立事务。 */
class ConcurrencyTest extends StockTestBase {

    @Autowired
    OutboundService outboundService;

    private OutboundReq req(String project, Long itemId, Long batchId, String qty) {
        OutboundReq r = new OutboundReq();
        r.setProjectNo(project);
        r.setUsage("并发测试");
        OutboundReq.Line l = new OutboundReq.Line();
        l.setItemId(itemId);
        l.setBatchId(batchId);
        l.setQty(new BigDecimal(qty));
        r.getLines().add(l);
        return r;
    }

    @Test
    void noOversellUnderConcurrency() throws Exception {
        Long item = newItem("1");
        // 50 个库存分布在 3 个批次, FEFO 自动分配 -> 同时考验条件更新与重新规划
        seedBatch(item, "20", "1", LocalDate.now().plusDays(5));
        seedBatch(item, "20", "1", LocalDate.now().plusDays(50));
        seedBatch(item, "10", "1", null);
        String project = newProject(null);
        int threads = 32;
        List<LoginUser> users = new ArrayList<>();
        for (int i = 0; i < threads; i++) users.add(newUser(Role.TEACHER, null));

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        Map<Integer, Integer> errors = new ConcurrentHashMap<>();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            LoginUser u = users.get(i);
            fs.add(pool.submit(() -> {
                start.await();
                try {
                    outboundService.submit(req(project, item, null, "2"), null, u);
                    ok.incrementAndGet();
                } catch (BizException e) {
                    errors.merge(e.getErrorCode().getCode(), 1, Integer::sum);
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : fs) f.get(120, TimeUnit.SECONDS);
        pool.shutdown();

        System.out.printf("[并发超卖测试] 线程=%d 成功=%d 失败=%s 最终库存=%s%n", threads, ok.get(), errors, totalStock(item));
        assertThat(ok.get()).isEqualTo(25);
        assertThat(errors).containsOnlyKeys(4001);
        assertThat(errors.get(4001)).isEqualTo(7);
        assertThat(totalStock(item)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_batch WHERE item_id = ? AND quantity < 0", Long.class, item)).isZero();
        BigDecimal outQty = jdbc.queryForObject("SELECT COALESCE(SUM(qty),0) FROM stock_transaction WHERE item_id = ? AND txn_type = 'OUT'", BigDecimal.class, item);
        assertThat(outQty).isEqualByComparingTo("50");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_document WHERE doc_type = 'OUT' AND project_no = ?", Long.class, project)).isEqualTo(25L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_batch WHERE item_id = ? AND status = 'DEPLETED'", Long.class, item)).isEqualTo(3L);
        assertReconciled(item);
    }

    @Test
    void sameBatchExplicitConcurrency() throws Exception {
        Long item = newItem("1");
        Long b = seedBatch(item, "50", "1", null);
        String project = newProject(null);
        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            LoginUser u = newUser(Role.LAB_ADMIN, null);
            fs.add(pool.submit(() -> {
                start.await();
                try {
                    outboundService.submit(req(project, item, b, "2"), null, u);
                    ok.incrementAndGet();
                } catch (BizException e) {
                    if (e.getErrorCode().getCode() == 4001) insufficient.incrementAndGet();
                    else throw e;
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : fs) f.get(120, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(25);
        assertThat(insufficient.get()).isEqualTo(7);
        assertThat(batchQty(b)).isEqualByComparingTo("0");
        assertThat(batchStatus(b)).isEqualTo("DEPLETED");
        assertReconciled(item);
    }

    /** 两种材料交叉顺序多行领用, 验证按 batchId 升序加锁不会死锁。 */
    @Test
    void multiLineCrossOrderNoDeadlock() throws Exception {
        Long a = newItem("1");
        Long c = newItem("1");
        Long ba = seedBatch(a, "1000", "1", null);
        Long bc = seedBatch(c, "1000", "1", null);
        String project = newProject(null);
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            boolean reverse = i % 2 == 0;
            LoginUser u = newUser(Role.TEACHER, null);
            fs.add(pool.submit(() -> {
                start.await();
                for (int k = 0; k < 5; k++) {
                    OutboundReq r = new OutboundReq();
                    r.setProjectNo(project);
                    r.setUsage("交叉");
                    OutboundReq.Line l1 = new OutboundReq.Line();
                    l1.setItemId(reverse ? c : a);
                    l1.setBatchId(reverse ? bc : ba);
                    l1.setQty(BigDecimal.ONE);
                    OutboundReq.Line l2 = new OutboundReq.Line();
                    l2.setItemId(reverse ? a : c);
                    l2.setBatchId(reverse ? ba : bc);
                    l2.setQty(BigDecimal.ONE);
                    r.setLines(List.of(l1, l2));
                    outboundService.submit(r, null, u);
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : fs) f.get(120, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(batchQty(ba)).isEqualByComparingTo("900");
        assertThat(batchQty(bc)).isEqualByComparingTo("900");
        assertReconciled(a);
        assertReconciled(c);
    }

    /** 同一学生并发提交, 月度限额严格不超。 */
    @Test
    void quotaIsStrictUnderConcurrency() throws Exception {
        Long item = newItem("10");
        seedBatch(item, "1000", "10", null);
        LoginUser student = newUser(Role.STUDENT, new BigDecimal("100"));
        String project = newProject(null);
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                start.await();
                try {
                    outboundService.submit(req(project, item, null, "3"), null, student); // 30 元/单
                    ok.incrementAndGet();
                } catch (BizException e) {
                    assertThat(e.getErrorCode().getCode()).isEqualTo(4002);
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : fs) f.get(120, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(3);
        assertReconciled(item);
    }
}
