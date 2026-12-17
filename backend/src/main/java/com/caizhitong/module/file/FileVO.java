package com.caizhitong.module.file;

import java.time.OffsetDateTime;

/** §22 FileVO。url 为下载相对路径。 */
public record FileVO(Long id, String originalName, String contentType, Long sizeBytes, String bizType, Long bizId,
                     String url, OffsetDateTime createdAt) {
}
