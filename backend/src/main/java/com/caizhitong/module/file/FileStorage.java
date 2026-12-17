package com.caizhitong.module.file;

import java.io.IOException;
import java.io.InputStream;

/** 对象存储抽象: MinIO 可用时用 MinIO, 否则回退本地目录。 */
public interface FileStorage {
    /** 存储标识, 写入 sys_file.bucket(MinIO 为桶名, 本地为 "local")。 */
    String bucket();

    void put(String objectKey, InputStream in, long size, String contentType) throws IOException;

    InputStream get(String objectKey) throws IOException;

    void delete(String objectKey) throws IOException;
}
