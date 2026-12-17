-- =====================================================================
-- 可选: 把 seed.py 生成的“模拟历史”流水回填到其模拟日期, 使仪表盘趋势图呈现 90 天分布。
--   seed.py 在领用单 remark 中写入了 "[模拟日期 YYYY-MM-DD]"; 本脚本据此修改时间戳, 不改变数量与金额。
--   执行(compose 部署):
--     docker compose -f deploy/docker-compose.yml exec -T postgres \
--       psql -U caizhitong -d caizhitong < deploy/seed/backdate.sql
-- ⚠ 仅用于演示环境! 会改动业务时间, 生产库禁止执行。执行后经费对应表若按 from/to 过滤, 需覆盖 90 天窗口。
-- =====================================================================
BEGIN;

-- 1) 领用单: 按 remark 中的模拟日期回填, 时刻取 09:00~17:59 之间的确定性"随机"值
WITH m AS (
    SELECT id,
           (substring(remark FROM '\[模拟日期 (\d{4}-\d{2}-\d{2})\]'))::date AS d
    FROM stock_document
    WHERE doc_type = 'OUT' AND remark LIKE '[模拟日期 %'
)
UPDATE stock_document s
SET created_at = (m.d + time '09:00' + ((s.id * 7919) % 32400) * interval '1 second') AT TIME ZONE 'Asia/Shanghai',
    approved_at = CASE WHEN s.approved_at IS NOT NULL
                       THEN (m.d + time '09:00' + ((s.id * 7919) % 32400 + 3600) * interval '1 second') AT TIME ZONE 'Asia/Shanghai'
                  END
FROM m
WHERE s.id = m.id AND m.d IS NOT NULL;

-- 2) 领用事务: 与所属单据同时刻
UPDATE stock_transaction t
SET create_time = COALESCE(d.approved_at, d.created_at)
FROM stock_document d
WHERE t.doc_id = d.id AND d.doc_type = 'OUT' AND d.remark LIKE '[模拟日期 %';

-- 3) 归还: 回填到原领用后 1~5 天(不晚于当前时间)
UPDATE stock_transaction r
SET create_time = LEAST(o.create_time + ((r.id % 5) + 1) * interval '1 day', now())
FROM stock_transaction o
WHERE r.txn_type = 'RETURN' AND r.ref_txn_id = o.id
  AND EXISTS (SELECT 1 FROM stock_document d WHERE d.id = o.doc_id AND d.remark LIKE '[模拟日期 %');

UPDATE stock_document rd
SET created_at = x.ct
FROM (SELECT doc_id, min(create_time) AS ct FROM stock_transaction WHERE txn_type = 'RETURN' GROUP BY doc_id) x
WHERE rd.id = x.doc_id AND rd.doc_type = 'RETURN' AND rd.remark = '实验结束归还未用完部分';

-- 4) 期初入库: 回填到 91 天前, 保证"先入后出"的时间顺序
UPDATE stock_document SET created_at = now() - interval '91 days'
WHERE doc_type = 'IN' AND remark = '演示数据: 期初入库';
UPDATE stock_transaction t SET create_time = d.created_at
FROM stock_document d WHERE t.doc_id = d.id AND d.doc_type = 'IN' AND d.remark = '演示数据: 期初入库';
UPDATE stock_batch b SET created_at = d.created_at
FROM stock_document d WHERE b.inbound_doc_id = d.id AND d.remark = '演示数据: 期初入库';

COMMIT;

SELECT date_trunc('week', create_time)::date AS 周, txn_type, count(*) AS 笔数, sum(amount) AS 金额
FROM stock_transaction GROUP BY 1, 2 ORDER BY 1, 2;
