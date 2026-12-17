package com.caizhitong.module.project.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 项目已领用金额增量表 project_usage 的定期合并(见 V23 迁移说明)。
 * <p>
 * 触发器对每条 OUT/RETURN 流水追加一行增量, 本任务把每个项目的多行合并为一行, 使读取成本保持 O(项目数)。
 * 单条语句完成"删除 + 按项目写回汇总": 删除与插入在同一快照内, 总额严格不变;
 * 合并期间新插入的增量不在 DELETE 的快照内, 保持原样, 下一轮再合并。
 * 多实例同时执行也安全: 同一行只能被一个 DELETE 成功删除(另一方等待后发现已删除, 不会重复计入)。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectUsageCompactor {
    private final JdbcTemplate jdbc;

    @Scheduled(fixedDelayString = "${czt.project-usage.compact-ms:30000}", initialDelay = 10000)
    public void compact() {
        try {
            Integer rows = jdbc.queryForObject("""
                    WITH d AS (
                        DELETE FROM project_usage
                         WHERE project_no IN (SELECT project_no FROM project_usage GROUP BY project_no HAVING count(*) > 1)
                        RETURNING project_no, out_amount, return_amount
                    ), ins AS (
                        INSERT INTO project_usage (project_no, out_amount, return_amount)
                        SELECT project_no, SUM(out_amount), SUM(return_amount) FROM d GROUP BY project_no
                        RETURNING 1
                    )
                    SELECT count(*)::int FROM ins
                    """, Integer.class);
            if (rows != null && rows > 0) {
                log.debug("项目领用金额增量已合并, 涉及 {} 个项目", rows);
            }
        } catch (Exception e) {
            log.warn("项目领用金额增量合并失败(不影响正确性, 下次重试)", e);
        }
    }
}
