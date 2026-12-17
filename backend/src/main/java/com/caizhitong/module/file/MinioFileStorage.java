package com.caizhitong.module.file;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;

import java.io.IOException;
import java.io.InputStream;

/** MinIO 对象存储。 */
public class MinioFileStorage implements FileStorage {
    private final MinioClient client;
    private final String bucket;

    public MinioFileStorage(MinioClient client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    /** 探测可用性: 桶不存在则创建。失败抛异常(调用方据此降级)。 */
    public void init() throws Exception {
        if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
            client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        }
    }

    @Override
    public String bucket() {
        return bucket;
    }

    @Override
    public void put(String objectKey, InputStream in, long size, String contentType) throws IOException {
        try {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(objectKey)
                    .stream(in, size, -1).contentType(contentType).build());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("MinIO 上传失败: " + e.getMessage(), e);
        }
    }

    @Override
    public InputStream get(String objectKey) throws IOException {
        try {
            return client.getObject(GetObjectArgs.builder().bucket(bucket).object(objectKey).build());
        } catch (Exception e) {
            throw new IOException("MinIO 读取失败: " + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String objectKey) throws IOException {
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectKey).build());
        } catch (Exception e) {
            throw new IOException("MinIO 删除失败: " + e.getMessage(), e);
        }
    }
}
