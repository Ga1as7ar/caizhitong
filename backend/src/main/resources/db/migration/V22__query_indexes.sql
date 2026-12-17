-- =====================================================================
-- 查询性能索引(基于 64 万流水/单据/审计日志的接口基准 loadtest/api-bench.py 与 EXPLAIN 分析)
--
-- 注意: Flyway 在事务内执行, 因此这里不使用 CREATE INDEX CONCURRENTLY。
--       生产库若已有大量数据, 建议在低峰期先手动执行对应的
--       CREATE INDEX CONCURRENTLY IF NOT EXISTS ... 语句, 再部署本迁移(IF NOT EXISTS 会直接跳过)。
-- =====================================================================

-- 关键字模糊搜索(ILIKE '%xx%')需要三元组索引, 普通 B-Tree 对前后通配无效
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------------------------------------------------------------------
-- stock_document: 单据列表
-- ---------------------------------------------------------------------
-- 无筛选的默认列表/深分页: 按创建时间倒序直接走索引, 避免对 64 万行排序
CREATE INDEX IF NOT EXISTS idx_doc_time ON stock_document (created_at DESC, id DESC);
-- 关键字搜索 单号/用途/备注
CREATE INDEX IF NOT EXISTS idx_doc_no_trgm ON stock_document USING gin (doc_no gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_doc_usage_trgm ON stock_document USING gin ("usage" gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_doc_remark_trgm ON stock_document USING gin (remark gin_trgm_ops);

-- ---------------------------------------------------------------------
-- stock_transaction: 流水查询/报表
-- ---------------------------------------------------------------------
-- 无筛选/按时间范围的流水列表与深分页
CREATE INDEX IF NOT EXISTS idx_txn_time ON stock_transaction (create_time DESC, id DESC);
-- 按类型(如 OUT)筛选的流水列表: 等值 + 排序一次满足
CREATE INDEX IF NOT EXISTS idx_txn_type_time_desc ON stock_transaction (txn_type, create_time DESC, id DESC);
-- 按项目号/学期筛选的流水列表(列表按 create_time DESC 排序)
CREATE INDEX IF NOT EXISTS idx_txn_project_time_desc ON stock_transaction (project_no, create_time DESC, id DESC)
    WHERE project_no IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_txn_semester_time ON stock_transaction (semester_code, create_time DESC, id DESC);
-- “我的流水”分页计数: 仅索引扫描(配合 VACUUM 维护的可见性映射), 避免回表
-- (idx_txn_user_time 已是 (user_id, create_time DESC), 计数可直接使用, 无需新增)

-- 项目已领用金额(usedAmount) 改由 V23 的聚合表 project_usage 提供

-- ---------------------------------------------------------------------
-- audit_log: 审计日志查询
-- ---------------------------------------------------------------------
-- “仅看失败操作”是常见审计诉求, 失败记录占比极低: 部分索引体积小且命中精准
CREATE INDEX IF NOT EXISTS idx_audit_failed ON audit_log (created_at DESC, id DESC) WHERE success = FALSE;
-- 默认列表/时间范围(已有 idx_audit_time (created_at DESC), 补 id 使排序完全走索引)
CREATE INDEX IF NOT EXISTS idx_audit_time_id ON audit_log (created_at DESC, id DESC);
DROP INDEX IF EXISTS idx_audit_time;
-- 关键字: 用户名/目标/IP/错误信息
CREATE INDEX IF NOT EXISTS idx_audit_username_trgm ON audit_log USING gin (username gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_audit_target_trgm ON audit_log USING gin (target gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_audit_ip_trgm ON audit_log USING gin (ip gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_audit_error_trgm ON audit_log USING gin (error_msg gin_trgm_ops);

-- ---------------------------------------------------------------------
-- 用户姓名模糊搜索(单据关键字会匹配申请人姓名)
-- ---------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_user_name_trgm ON sys_user USING gin (name gin_trgm_ops);

ANALYZE stock_document;
ANALYZE stock_transaction;
ANALYZE audit_log;
