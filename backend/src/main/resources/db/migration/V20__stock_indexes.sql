-- =====================================================================
-- 库存业务模块(成员B)补充索引
-- =====================================================================
-- 扫码解析: 厂商原码/二维码内容精确匹配 (高频接口, 必须走索引)
CREATE INDEX IF NOT EXISTS idx_batch_barcode ON stock_batch (barcode);
-- /batches?itemId= 查询任意状态批次
CREATE INDEX IF NOT EXISTS idx_batch_item_all ON stock_batch (item_id, id DESC);
-- 归还事务回溯原领用事务
CREATE INDEX IF NOT EXISTS idx_txn_ref ON stock_transaction (ref_txn_id) WHERE ref_txn_id IS NOT NULL;
-- 我的可归还领用: user_id + OUT 且未还清
CREATE INDEX IF NOT EXISTS idx_txn_returnable ON stock_transaction (user_id, create_time DESC)
    WHERE txn_type = 'OUT' AND qty > returned_qty;
-- 单据按项目查询 / 审批列表 JOIN project
CREATE INDEX IF NOT EXISTS idx_doc_project ON stock_document (project_no, created_at DESC) WHERE project_no IS NOT NULL;
-- 盘点列表按状态
CREATE INDEX IF NOT EXISTS idx_stocktake_status ON stocktake (status, created_at DESC);
