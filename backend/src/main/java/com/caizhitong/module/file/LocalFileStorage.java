package com.caizhitong.module.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** 本地目录存储(开发/演示环境免依赖, 或 MinIO 不可用时降级)。 */
public class LocalFileStorage implements FileStorage {
    public static final String BUCKET = "local";
    private final Path root;

    public LocalFileStorage(String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    @Override
    public String bucket() {
        return BUCKET;
    }

    Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("非法对象路径: " + key);
        return p;
    }

    @Override
    public void put(String objectKey, InputStream in, long size, String contentType) throws IOException {
        Path p = resolve(objectKey);
        Files.createDirectories(p.getParent());
        Path tmp = Files.createTempFile(p.getParent(), ".upload-", ".tmp");
        try {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Override
    public InputStream get(String objectKey) throws IOException {
        return Files.newInputStream(resolve(objectKey));
    }

    @Override
    public void delete(String objectKey) throws IOException {
        Files.deleteIfExists(resolve(objectKey));
    }
}
