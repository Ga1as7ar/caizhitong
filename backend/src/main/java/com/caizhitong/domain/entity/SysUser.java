package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 系统用户 (sys_user) */
@Data
@TableName("sys_user")
public class SysUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    @JsonIgnore
    private String passwordHash;
    private String ldapUid;
    private String name;
    /** GUEST/STUDENT/LAB_ADMIN/TEACHER/PURCHASER/ADMIN */
    private String role;
    private String email;
    private String phone;
    private String dept;
    private String studentNo;
    /** 个人月度领用金额限额, null=系统默认 */
    private BigDecimal monthlyQuota;
    private Boolean noviceMode;
    private Boolean enabled;
    private OffsetDateTime lastLoginAt;
    private Integer tokenVersion;
    /** 逻辑删除 0/1 */
    @TableLogic
    private Integer deleted;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
