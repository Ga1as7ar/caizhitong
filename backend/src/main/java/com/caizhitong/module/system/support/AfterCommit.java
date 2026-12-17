package com.caizhitong.module.system.support;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行(缓存失效等)。若在事务内调用, 先立即执行一次, 提交后再执行一次:
 * 立即执行保证本事务后续读取不命中旧缓存, 提交后执行防止"失效→其它线程读到未提交前的旧数据回填缓存"的竞态。
 * 不在事务内则直接执行。
 */
public final class AfterCommit {
    private AfterCommit() {
    }

    public static void run(Runnable action) {
        action.run();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        }
    }
}
