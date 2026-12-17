package com.caizhitong.module.alert;

import com.caizhitong.common.event.StockChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 预警触发入口:
 * <ul>
 *   <li>库存事务提交后(AFTER_COMMIT)把受影响材料放入待评估集合, 由后台每秒合并评估一次
 *       (高并发扫码领用时, 同一材料 1 秒内的 N 次变动只评估 1 次, 大幅降低数据库负载;
 *       不阻塞领用/入库请求, 也不会读到未提交数据);</li>
 *   <li>每日 ${czt.alert.scan-cron} 定时全量扫描(配置为 "-" 时禁用)。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertEventListener {
    private final AlertService alertService;
    private final AlertNotifier notifier;

    /** 待评估材料 ID(去重)。 */
    private final Set<Long> pending = ConcurrentHashMap.newKeySet();

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStockChanged(StockChangedEvent e) {
        if (e.itemIds() != null) pending.addAll(e.itemIds());
    }

    /** 每秒合并评估一次(fixedDelay: 上一轮完成后再计时, 不会重叠执行)。 */
    @Scheduled(fixedDelayString = "${czt.alert.coalesce-ms:1000}", initialDelay = 1000)
    public void flushPending() {
        if (pending.isEmpty()) return;
        List<Long> ids = new ArrayList<>(pending);
        pending.removeAll(ids);
        try {
            AlertService.EvaluateResult r = alertService.evaluate(ids);
            if (!r.created().isEmpty()) notifier.notifyPending();
        } catch (Exception ex) {
            // 评估失败: 放回集合, 下一轮重试
            pending.addAll(ids);
            log.error("库存变动后预警评估失败, 将重试: items={}", ids, ex);
        }
    }

    @Scheduled(cron = "${czt.alert.scan-cron}", zone = "Asia/Shanghai")
    public void dailyScan() {
        log.info("开始每日预警全量扫描");
        alertService.evaluate(null);
        notifier.notifyPending();
    }
}
