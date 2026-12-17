package com.caizhitong.module.user.service;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;

/** 密码强度策略: 8~64 位, 同时包含字母和数字, 不含空白字符。 */
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final String MESSAGE = "密码需 8~64 位且同时包含字母和数字, 不能含空格";

    private PasswordPolicy() {
    }

    public static boolean isStrong(String pwd) {
        if (pwd == null || pwd.length() < MIN_LENGTH || pwd.length() > MAX_LENGTH) return false;
        boolean letter = false;
        boolean digit = false;
        for (int i = 0; i < pwd.length(); i++) {
            char c = pwd.charAt(i);
            if (Character.isWhitespace(c)) return false;
            if (c < 128 && Character.isLetter(c)) letter = true;
            else if (c >= '0' && c <= '9') digit = true;
        }
        return letter && digit;
    }

    public static void check(String pwd) {
        if (!isStrong(pwd)) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, MESSAGE);
        }
    }
}
