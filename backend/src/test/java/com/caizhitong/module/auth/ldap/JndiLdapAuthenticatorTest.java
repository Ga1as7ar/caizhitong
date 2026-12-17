package com.caizhitong.module.auth.ldap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** JNDI LDAP 实现的纯单元测试(不连接目录服务)。 */
class JndiLdapAuthenticatorTest {

    @Test
    void userDnIsBuiltFromPatternAndEscaped() {
        var a = new JndiLdapAuthenticator(new LdapProperties(true, "ldap://localhost:389", "dc=school,dc=edu", "uid={0},ou=people"));
        assertThat(a.userDn("zhangsan")).isEqualTo("uid=zhangsan,ou=people,dc=school,dc=edu");
        // DN 注入字符被转义
        assertThat(a.userDn("a,ou=admins")).isEqualTo("uid=a\\,ou\\=admins,ou=people,dc=school,dc=edu");
        assertThat(JndiLdapAuthenticator.escapeDn("#x ")).isEqualTo("\\#x\\ ");
    }

    @Test
    void emptyPasswordNeverAuthenticates() {
        // 空密码在 LDAP 中等价匿名绑定, 必须在发起连接前拒绝
        var a = new JndiLdapAuthenticator(new LdapProperties(true, "ldap://127.0.0.1:1", "", null));
        assertThat(a.authenticate("u", "")).isEmpty();
        assertThat(a.authenticate("", "p")).isEmpty();
        assertThat(a.enabled()).isTrue();
    }
}
