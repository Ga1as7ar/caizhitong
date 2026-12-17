package com.caizhitong.module.stock.outbound;

import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.StockBatch;
import com.caizhitong.module.stock.ledger.StockLedgerMapper;
import com.caizhitong.module.stock.ledger.StockLedgerService;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 领用分配规划(只读, 不加锁): 校验材料/批次, 为未指定批次的行按 FEFO 分配(可拆多批次), 估算金额。
 * 规划结果只是"意图", 真正的并发安全由 {@link StockLedgerService} 的条件更新保证;
 * 若规划时可用的批次在扣减时已被并发领走, 记账层抛 StaleAllocationException, 由执行器回滚后重新规划。
 */
@Component
@RequiredArgsConstructor
public class OutboundPlanner {
    private final StockRefMapper refMapper;
    private final StockLedgerMapper ledgerMapper;

    /** 申请行(来自请求或待审批 payload)。 */
    public record ReqLine(Long itemId, Long batchId, BigDecimal qty) {
    }

    /** 一笔批次分配。lineIndex 指向申请行。 */
    public record Alloc(int lineIndex, Long itemId, Long batchId, BigDecimal qty, BigDecimal unitPrice, boolean auto) {
        public BigDecimal amount() {
            return StockLedgerService.amount(qty, unitPrice);
        }
    }

    public record Problem(ErrorCode code, Long itemId, String itemName, String message) {
    }

    public record Plan(List<Alloc> allocs, Map<Long, MaterialItem> items, BigDecimal totalAmount, List<Problem> problems) {
        public boolean ok() {
            return problems.isEmpty();
        }

        public BigDecimal lineAmount(int idx) {
            return allocs.stream().filter(a -> a.lineIndex() == idx).map(Alloc::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    public Plan plan(List<ReqLine> lines) {
        List<Problem> problems = new ArrayList<>();
        List<Alloc> allocs = new ArrayList<>();
        LocalDate today = LocalDate.now(DocNoGenerator.ZONE);

        Set<Long> itemIds = lines.stream().map(ReqLine::itemId).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, MaterialItem> items = itemIds.isEmpty() ? Map.of()
                : refMapper.selectItems(itemIds).stream().collect(Collectors.toMap(MaterialItem::getId, Function.identity()));

        Set<Long> batchIds = lines.stream().map(ReqLine::batchId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, StockBatch> batches = batchIds.isEmpty() ? Map.of()
                : refMapper.selectBatches(batchIds).stream().collect(Collectors.toMap(StockBatch::getId, Function.identity()));

        // 同一批次被多行占用时累计, 避免一张单内自己超分配
        Map<Long, BigDecimal> reserved = new HashMap<>();
        List<Integer> autoLines = new ArrayList<>();

        for (int idx = 0; idx < lines.size(); idx++) {
            ReqLine l = lines.get(idx);
            MaterialItem item = items.get(l.itemId());
            if (!validLine(l, item, problems)) continue;
            if (l.batchId() == null) {
                autoLines.add(idx);
                continue;
            }
            StockBatch b = batches.get(l.batchId());
            String name = item.getName();
            if (b == null) {
                problems.add(new Problem(ErrorCode.NOT_FOUND, l.itemId(), name, "批次不存在"));
            } else if (!b.getItemId().equals(l.itemId())) {
                problems.add(new Problem(ErrorCode.BAD_REQUEST, l.itemId(), name, "批次 " + b.getBatchCode() + " 不属于该材料"));
            } else if (StockConst.BATCH_DEPLETED.equals(b.getStatus())) {
                problems.add(new Problem(ErrorCode.STOCK_INSUFFICIENT, l.itemId(), name, "批次 " + b.getBatchCode() + " 库存不足(已耗尽)"));
            } else if (!StockConst.BATCH_ACTIVE.equals(b.getStatus())) {
                problems.add(new Problem(ErrorCode.BATCH_UNAVAILABLE, l.itemId(), name, "批次 " + b.getBatchCode() + " 不可用(" + b.getStatus() + ")"));
            } else if (b.getExpireDate() != null && b.getExpireDate().isBefore(today)) {
                problems.add(new Problem(ErrorCode.BATCH_UNAVAILABLE, l.itemId(), name, "批次 " + b.getBatchCode() + " 已过期(" + b.getExpireDate() + "), 不可领用"));
            } else {
                BigDecimal left = b.getQuantity().subtract(reserved.getOrDefault(b.getId(), BigDecimal.ZERO));
                if (left.compareTo(l.qty()) < 0) {
                    problems.add(new Problem(ErrorCode.STOCK_INSUFFICIENT, l.itemId(), name,
                            "批次 " + b.getBatchCode() + " 库存不足: 可用 " + plain(left) + item.getUnit() + ", 需要 " + plain(l.qty())));
                } else {
                    reserved.merge(b.getId(), l.qty(), BigDecimal::add);
                    allocs.add(new Alloc(idx, l.itemId(), b.getId(), l.qty(), b.getUnitPrice(), false));
                }
            }
        }

        if (!autoLines.isEmpty()) {
            Set<Long> autoItems = autoLines.stream().map(i -> lines.get(i).itemId()).collect(Collectors.toSet());
            Map<Long, List<StockBatch>> candidates = ledgerMapper.selectFefoCandidates(autoItems, today).stream()
                    .collect(Collectors.groupingBy(StockBatch::getItemId));
            for (int idx : autoLines) {
                ReqLine l = lines.get(idx);
                MaterialItem item = items.get(l.itemId());
                BigDecimal need = l.qty();
                List<Alloc> lineAllocs = new ArrayList<>();
                Map<Long, BigDecimal> tmp = new HashMap<>();
                for (StockBatch b : candidates.getOrDefault(l.itemId(), List.of())) {
                    if (need.signum() == 0) break;
                    BigDecimal left = b.getQuantity().subtract(reserved.getOrDefault(b.getId(), BigDecimal.ZERO));
                    if (left.signum() <= 0) continue;
                    BigDecimal take = left.min(need);
                    lineAllocs.add(new Alloc(idx, l.itemId(), b.getId(), take, b.getUnitPrice(), true));
                    tmp.merge(b.getId(), take, BigDecimal::add);
                    need = need.subtract(take);
                }
                if (need.signum() > 0) {
                    problems.add(new Problem(ErrorCode.STOCK_INSUFFICIENT, l.itemId(), item.getName(),
                            "库存不足: 可用 " + plain(l.qty().subtract(need)) + item.getUnit() + ", 需要 " + plain(l.qty())));
                } else {
                    tmp.forEach((k, v) -> reserved.merge(k, v, BigDecimal::add));
                    allocs.addAll(lineAllocs);
                }
            }
        }
        BigDecimal total = allocs.stream().map(Alloc::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Plan(allocs, items, total, problems);
    }

    private static boolean validLine(ReqLine l, MaterialItem item, List<Problem> problems) {
        if (item == null) {
            problems.add(new Problem(ErrorCode.NOT_FOUND, l.itemId(), null, "材料不存在"));
            return false;
        }
        if (!Boolean.TRUE.equals(item.getEnabled())) {
            problems.add(new Problem(ErrorCode.BAD_REQUEST, l.itemId(), item.getName(), "材料已停用, 不可领用"));
            return false;
        }
        if (l.qty() == null || l.qty().signum() <= 0) {
            problems.add(new Problem(ErrorCode.VALIDATION_FAILED, l.itemId(), item.getName(), "数量必须大于 0"));
            return false;
        }
        if (l.qty().stripTrailingZeros().scale() > 3) {
            problems.add(new Problem(ErrorCode.VALIDATION_FAILED, l.itemId(), item.getName(), "数量最多 3 位小数"));
            return false;
        }
        return true;
    }

    static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
