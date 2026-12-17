-- =====================================================================
-- 热点表 autovacuum 调优
--
-- stock_transaction / stock_document / audit_log 只追加, 默认 autovacuum 要等新增行达到表的 20% 才触发 ANALYZE/VACUUM。
-- 64 万行时意味着要再写入 12 万行才会刷新可见性映射, 期间"我的流水"等分页计数的仅索引扫描
-- 不得不大量回表(Heap Fetches), 统计信息也会过时导致选错执行计划。
-- 改为按固定行数触发(insert_threshold), 并降低比例因子; 小表 stock_batch/material_item 更新极频繁,
-- 及时清理死元组以保持热点行所在页紧凑。
-- =====================================================================
ALTER TABLE stock_transaction SET (
    autovacuum_vacuum_insert_threshold = 20000,
    autovacuum_vacuum_insert_scale_factor = 0.01,
    autovacuum_analyze_threshold = 20000,
    autovacuum_analyze_scale_factor = 0.02
);
ALTER TABLE stock_document SET (
    autovacuum_vacuum_insert_threshold = 20000,
    autovacuum_vacuum_insert_scale_factor = 0.01,
    autovacuum_vacuum_scale_factor = 0.05,
    autovacuum_analyze_threshold = 20000,
    autovacuum_analyze_scale_factor = 0.02
);
ALTER TABLE audit_log SET (
    autovacuum_vacuum_insert_threshold = 50000,
    autovacuum_vacuum_insert_scale_factor = 0.02,
    autovacuum_analyze_scale_factor = 0.05
);
ALTER TABLE stock_batch SET (autovacuum_vacuum_threshold = 1000, autovacuum_vacuum_scale_factor = 0, fillfactor = 70);
ALTER TABLE material_item SET (autovacuum_vacuum_threshold = 1000, autovacuum_vacuum_scale_factor = 0, fillfactor = 70);
ALTER TABLE user_month_usage SET (autovacuum_vacuum_threshold = 1000, autovacuum_vacuum_scale_factor = 0, fillfactor = 70);
ALTER TABLE project_usage SET (autovacuum_vacuum_threshold = 1000, autovacuum_vacuum_scale_factor = 0);
