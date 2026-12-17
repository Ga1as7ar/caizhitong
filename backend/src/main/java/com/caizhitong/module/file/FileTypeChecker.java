package com.caizhitong.module.file;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * 扩展名白名单 + 文件头魔数校验(防止改扩展名上传可执行文件/脚本)。
 * doc/xls 为 OLE2(D0 CF 11 E0), docx/xlsx 为 ZIP(50 4B 03 04)。
 */
public final class FileTypeChecker {
    private FileTypeChecker() {
    }

    record Type(String contentType, byte[][] magics) {
    }

    private static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] PDF = {'%', 'P', 'D', 'F', '-'};
    private static final byte[] OLE = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
    private static final byte[] ZIP = {'P', 'K', 0x03, 0x04};

    static final Map<String, Type> TYPES = Map.of(
            "jpg", new Type("image/jpeg", new byte[][]{JPG}),
            "jpeg", new Type("image/jpeg", new byte[][]{JPG}),
            "png", new Type("image/png", new byte[][]{PNG}),
            "webp", new Type("image/webp", new byte[][]{RIFF}),
            "pdf", new Type("application/pdf", new byte[][]{PDF}),
            "doc", new Type("application/msword", new byte[][]{OLE}),
            "docx", new Type("application/vnd.openxmlformats-officedocument.wordprocessingml.document", new byte[][]{ZIP}),
            "xls", new Type("application/vnd.ms-excel", new byte[][]{OLE}),
            "xlsx", new Type("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[][]{ZIP}));

    public static String extension(String name) {
        if (name == null) return "";
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** 校验并返回规范的 Content-Type。 */
    public static String check(String ext, byte[] head) {
        Type t = TYPES.get(ext);
        if (t == null) {
            throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED, "不支持的文件类型, 仅允许: jpg/png/webp/pdf/doc/docx/xls/xlsx");
        }
        for (byte[] m : t.magics()) {
            if (head.length >= m.length && Arrays.equals(Arrays.copyOf(head, m.length), m)) {
                if ("webp".equals(ext) && (head.length < 12 || head[8] != 'W' || head[9] != 'E' || head[10] != 'B' || head[11] != 'P')) {
                    break;
                }
                return t.contentType();
            }
        }
        throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED, "文件内容与扩展名不符(." + ext + ")");
    }
}
