package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.OffsetDateTime;
import lombok.Data;

/** 站内通知 (sys_notification) */
@Data
@TableName("sys_notification")
public class SysNotification {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    /** ALERT/APPROVAL/INBOUND/SYSTEM */
    private String type;
    private String title;
    private String content;
    private String link;
    private Boolean isRead;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
}
