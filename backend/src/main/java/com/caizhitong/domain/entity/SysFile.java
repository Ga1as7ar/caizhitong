package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.OffsetDateTime;
import lombok.Data;

/** 文件元数据(MinIO) (sys_file) */
@Data
@TableName("sys_file")
public class SysFile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String bucket;
    private String objectKey;
    private String originalName;
    private String contentType;
    private Long sizeBytes;
    private String sha256;
    /** ITEM_MANUAL/ITEM_IMAGE/CONTRACT/RETURN_PHOTO/SCRAP_PHOTO/REPORT */
    private String bizType;
    private Long bizId;
    private Long uploaderId;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
}
