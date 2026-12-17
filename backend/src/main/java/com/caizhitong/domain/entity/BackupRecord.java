package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.OffsetDateTime;
import lombok.Data;

/** 备份记录 (backup_record) */
@Data
@TableName("backup_record")
public class BackupRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String fileName;
    private Long sizeBytes;
    private String status;
    private String message;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
}
