package com.caizhitong.module.support;

import com.caizhitong.support.IntegrationTestBase;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.function.BooleanSupplier;

/** 模块 C 测试基类: mock 邮件发送(测试环境无 SMTP), 并提供简单轮询等待工具。 */
public abstract class ModuleTestBase extends IntegrationTestBase {
    @MockitoBean
    protected JavaMailSender mailSender;

    /** 轮询等待条件成立(替代 Awaitility), 超时抛 AssertionError。 */
    protected static void await(long timeoutMs, BooleanSupplier cond, String what) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new AssertionError("等待超时: " + what);
    }
}
