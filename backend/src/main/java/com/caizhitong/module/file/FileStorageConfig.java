package com.caizhitong.module.file;

import io.minio.MinioClient;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;

import java.util.concurrent.TimeUnit;

/**
 * 存储选择: 启动时探测 MinIO(短超时), 可用则使用 MinIO 并确保桶存在; 不可用(或 czt.minio.enabled=false)降级为本地目录。
 * 已有文件按 sys_file.bucket 路由: bucket=local 的旧文件即使之后启用 MinIO 也仍从本地读取。
 */
@Slf4j
@Configuration
public class FileStorageConfig {

    @Bean
    public LocalFileStorage localFileStorage(@Value("${czt.storage.local-dir:./data/files}") String dir) {
        return new LocalFileStorage(dir);
    }

    /** 主存储(新文件写入此处)。 */
    @Bean
    @Primary
    public FileStorage fileStorage(LocalFileStorage local,
                                   @Value("${czt.minio.enabled:true}") boolean enabled,
                                   @Value("${czt.minio.endpoint:}") String endpoint,
                                   @Value("${czt.minio.access-key:}") String accessKey,
                                   @Value("${czt.minio.secret-key:}") String secretKey,
                                   @Value("${czt.minio.bucket:caizhitong}") String bucket) {
        if (!enabled || !StringUtils.hasText(endpoint)) {
            log.info("MinIO 未启用, 文件存储使用本地目录: {}", local.root());
            return local;
        }
        try {
            OkHttpClient http = new OkHttpClient.Builder()
                    .connectTimeout(2, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
                    .writeTimeout(60, TimeUnit.SECONDS).retryOnConnectionFailure(false).build();
            MinioClient client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey)
                    .httpClient(http).build();
            MinioFileStorage minio = new MinioFileStorage(client, bucket);
            minio.init();
            log.info("文件存储使用 MinIO: {} / {}", endpoint, bucket);
            return minio;
        } catch (Exception e) {
            log.warn("MinIO 不可用({}), 降级为本地目录: {}", e.getMessage(), local.root());
            return local;
        }
    }
}
