-- =====================================================================
-- 模块 A(基础资料) 初始数据
--   * 游客账号 guest: 角色 GUEST, 无密码(不可密码登录), 仅供 /auth/guest 签发只读 token
--   * 示例学期 2026-2027-1 并设为当前学期
-- =====================================================================

INSERT INTO sys_user (username, password_hash, name, role, novice_mode, enabled)
SELECT 'guest', NULL, '游客', 'GUEST', TRUE, TRUE
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'guest' AND deleted = 0);

UPDATE semester SET is_current = FALSE WHERE is_current AND code <> '2026-2027-1';

INSERT INTO semester (code, name, start_date, end_date, is_current)
VALUES ('2026-2027-1', '2026-2027学年第一学期', DATE '2026-09-01', DATE '2027-01-20', TRUE)
ON CONFLICT (code) DO NOTHING;
