package com.caizhitong.module.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.domain.mapper.SysUserMapper;
import com.caizhitong.security.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 内置游客账号(用户名 guest, 角色 GUEST, 无密码不可密码登录)。
 * V10 迁移脚本已插入; 若被误删, 启动时与首次游客登录时自动重建。管理员可通过禁用该账号关闭游客访问。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GuestAccountService {
    public static final String GUEST_USERNAME = "guest";

    private final SysUserMapper userMapper;

    @EventListener(ApplicationReadyEvent.class)
    public void ensureOnStartup() {
        try {
            ensureGuest();
        } catch (Exception e) {
            log.warn("初始化游客账号失败(首次游客登录时会重试): {}", e.getMessage());
        }
    }

    /** 返回游客账号, 不存在则创建(并发创建由唯一索引兜底)。 */
    public SysUser ensureGuest() {
        SysUser u = find();
        if (u != null) return u;
        SysUser g = new SysUser();
        g.setUsername(GUEST_USERNAME);
        g.setName("游客");
        g.setRole(Role.GUEST.name());
        g.setNoviceMode(true);
        g.setEnabled(true);
        g.setTokenVersion(0);
        try {
            userMapper.insert(g);
            log.info("已创建内置游客账号 guest");
            return userMapper.selectById(g.getId());
        } catch (DuplicateKeyException e) {
            return find();
        }
    }

    private SysUser find() {
        return userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, GUEST_USERNAME));
    }
}
