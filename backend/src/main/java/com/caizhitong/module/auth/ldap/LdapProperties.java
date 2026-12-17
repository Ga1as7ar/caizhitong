package com.caizhitong.module.auth.ldap;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * LDAP 配置(czt.ldap.*)。
 *
 * @param enabled       是否启用(默认 false)
 * @param url           如 ldap://ldap.school.edu.cn:389
 * @param baseDn        如 dc=school,dc=edu,dc=cn
 * @param userDnPattern 用户 DN 模板, {0} 替换为用户名, 如 uid={0},ou=people(会自动拼接 baseDn)
 */
@ConfigurationProperties(prefix = "czt.ldap")
public record LdapProperties(boolean enabled, String url, String baseDn, String userDnPattern) {
    public LdapProperties {
        if (userDnPattern == null || userDnPattern.isBlank()) userDnPattern = "uid={0},ou=people";
    }
}
