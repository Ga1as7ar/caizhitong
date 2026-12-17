package com.caizhitong.module.stock.outbound;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.sysconfig.SysConfigService;
import com.caizhitong.module.stock.support.StockRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 学生月度领用限额: 本月(OUT 金额 − RETURN 金额) + 本单金额 ≤ 限额(sys_user.monthly_quota ?? 系统默认)。
 * 非学生不受限。并发下通过按用户的事务级 advisory lock 串行化同一学生的领用, 保证不会两单同时"刚好未超"。
 */
@Service
@RequiredArgsConstructor
public class QuotaService {
    private final StockRefMapper refMapper;
    private final SysConfigService sysConfig;

    public record QuotaInfo(BigDecimal quota, BigDecimal used) {
    }

    /** 一次往返读取 个人限额 + 本月已用。 */
    public QuotaInfo info(Long userId) {
        return toInfo(refMapper.selectQuotaRow(userId));
    }

    private QuotaInfo toInfo(StockRefMapper.QuotaRow row) {
        BigDecimal quota = row == null ? null : row.getQuota();
        if (quota == null) {
            quota = sysConfig.getDecimal(SysConfigService.Keys.MONTHLY_QUOTA_DEFAULT, new BigDecimal("2000"));
        }
        BigDecimal used = row == null || row.getUsed() == null ? BigDecimal.ZERO : row.getUsed();
        return new QuotaInfo(quota, used);
    }

    public boolean exceeds(QuotaInfo info, BigDecimal amount) {
        return info.used().add(amount).compareTo(info.quota()) > 0;
    }

    /**
     * 事务内调用: 加用户级锁后校验, 超限抛 4002。
     * 注意加锁必须是独立语句: READ COMMITTED 下每条语句在开始时取快照, 若把加锁和读取合在一条 SQL,
     * 等锁期间别人提交的领用对本语句不可见, 会导致限额被突破。
     */
    public void lockAndCheck(Long userId, BigDecimal amount) {
        refMapper.lockUserQuota(userId);
        QuotaInfo info = info(userId);
        if (exceeds(info, amount)) {
            throw new BizException(ErrorCode.QUOTA_EXCEEDED, String.format("超出个人月度领用限额: 限额 %s 元, 本月已领 %s 元, 本单 %s 元",
                    info.quota().toPlainString(), info.used().toPlainString(), amount.toPlainString()));
        }
    }

    public BigDecimal approvalThreshold() {
        return sysConfig.getDecimal(SysConfigService.Keys.APPROVAL_THRESHOLD, new BigDecimal("500"));
    }
}
