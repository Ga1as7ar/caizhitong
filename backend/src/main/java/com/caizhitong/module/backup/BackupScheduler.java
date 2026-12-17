package com.caizhitong.module.backup;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日定时全量备份(${czt.backup.cron}, 配置为 "-" 时禁用)。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackupScheduler {
    private final BackupService service;

    @Scheduled(cron = "${czt.backup.cron}", zone = "Asia/Shanghai")
    public void daily() {
        try {
            service.run();
        } catch (Exception e) {
            log.error("定时备份异常", e);
        }
    }
}
