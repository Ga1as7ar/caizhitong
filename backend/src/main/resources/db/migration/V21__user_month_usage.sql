-- =====================================================================
-- 学生月度领用金额聚合表(性能优化)
--   原实现每次领用/预检都对该用户本月全部 OUT/RETURN 流水做 SUM, 随流水增长线性变慢;
--   改为在记账事务内增量维护 (user_id, month) 聚合行, 限额校验 O(1)。
--   口径与原 SUM 完全一致: 月份按 Asia/Shanghai 的 create_time 计, 归属人为 stock_transaction.user_id
--   (归还记在原领用人名下), used = out_amount - return_amount。
-- =====================================================================
CREATE TABLE user_month_usage (
    user_id       BIGINT        NOT NULL,
    month         DATE          NOT NULL,              -- 当月 1 日
    out_amount    NUMERIC(14,2) NOT NULL DEFAULT 0,
    return_amount NUMERIC(14,2) NOT NULL DEFAULT 0,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, month)
);
COMMENT ON TABLE user_month_usage IS '用户月度领用金额聚合(由库存记账核心在同一事务内增量维护)';

-- 回填历史数据
INSERT INTO user_month_usage (user_id, month, out_amount, return_amount)
SELECT user_id,
       date_trunc('month', create_time AT TIME ZONE 'Asia/Shanghai')::date,
       COALESCE(SUM(amount) FILTER (WHERE txn_type = 'OUT'), 0),
       COALESCE(SUM(amount) FILTER (WHERE txn_type = 'RETURN'), 0)
FROM stock_transaction
WHERE txn_type IN ('OUT', 'RETURN')
GROUP BY 1, 2;
