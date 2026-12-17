package com.caizhitong.module.auth.ldap;

import java.util.Optional;

/**
 * 统一身份认证(LDAP)扩展点。czt.ldap.enabled=true 时登录先走 LDAP, 成功则以 LDAP 结果为准。
 */
public interface LdapAuthenticator {

    /** 是否启用 LDAP 认证。 */
    boolean enabled();

    /**
     * 使用用户名/密码进行 bind 认证。
     *
     * @return 认证成功返回目录中的用户信息; 凭据错误返回 empty
     * @throws LdapUnavailableException 目录服务不可达等基础设施错误(调用方可回退本地认证)
     */
    Optional<LdapUser> authenticate(String username, String password);

    /** LDAP 用户信息(name/email 可能为空, 取不到时使用用户名)。 */
    record LdapUser(String uid, String name, String email) {
    }

    class LdapUnavailableException extends RuntimeException {
        public LdapUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
