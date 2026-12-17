package com.caizhitong.module.auth.ldap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.naming.AuthenticationException;
import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import java.util.Hashtable;
import java.util.Optional;

/**
 * 基于 JDK JNDI(javax.naming) 的 LDAP simple bind 认证实现, 无需额外依赖。
 * 用户 DN = userDnPattern 中 {0} 替换为(经 RFC 4514 转义的)用户名, 再拼接 baseDn。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JndiLdapAuthenticator implements LdapAuthenticator {

    private static final String CONNECT_TIMEOUT_MS = "3000";
    private static final String READ_TIMEOUT_MS = "5000";

    private final LdapProperties props;

    @Override
    public boolean enabled() {
        return props.enabled();
    }

    @Override
    public Optional<LdapUser> authenticate(String username, String password) {
        // 空密码在 LDAP 中会被视为"匿名绑定"而成功, 必须拒绝
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            return Optional.empty();
        }
        String dn = userDn(username);
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        env.put(Context.PROVIDER_URL, props.url());
        env.put(Context.SECURITY_AUTHENTICATION, "simple");
        env.put(Context.SECURITY_PRINCIPAL, dn);
        env.put(Context.SECURITY_CREDENTIALS, password);
        env.put("com.sun.jndi.ldap.connect.timeout", CONNECT_TIMEOUT_MS);
        env.put("com.sun.jndi.ldap.read.timeout", READ_TIMEOUT_MS);
        DirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            String name = username;
            String email = null;
            try {
                Attributes attrs = ctx.getAttributes(dn, new String[]{"cn", "displayName", "mail"});
                String display = attr(attrs, "displayName");
                name = display != null ? display : Optional.ofNullable(attr(attrs, "cn")).orElse(username);
                email = attr(attrs, "mail");
            } catch (NamingException e) {
                log.debug("读取 LDAP 用户属性失败(忽略): {}", e.getMessage());
            }
            return Optional.of(new LdapUser(username, name, email));
        } catch (AuthenticationException e) {
            return Optional.empty();
        } catch (NamingException e) {
            throw new LdapUnavailableException("LDAP 服务不可用: " + e.getMessage(), e);
        } finally {
            if (ctx != null) {
                try {
                    ctx.close();
                } catch (NamingException ignored) {
                    // 忽略关闭异常
                }
            }
        }
    }

    String userDn(String username) {
        String rdn = props.userDnPattern().replace("{0}", escapeDn(username));
        String base = props.baseDn();
        return base == null || base.isBlank() ? rdn : rdn + "," + base;
    }

    private static String attr(Attributes attrs, String id) throws NamingException {
        Attribute a = attrs.get(id);
        Object v = a == null ? null : a.get();
        return v == null ? null : v.toString();
    }

    /** RFC 4514 DN 值转义, 防止 DN 注入。 */
    static String escapeDn(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean edge = (i == 0 && (c == ' ' || c == '#')) || (i == value.length() - 1 && c == ' ');
            if (edge || ",+\"\\<>;=".indexOf(c) >= 0) {
                sb.append('\\');
            }
            if (c == 0) {
                sb.append("\\00");
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
