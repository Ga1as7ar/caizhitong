package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.caizhitong.common.config.JsonbTypeHandler;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 材料类目 (material_category) */
@Data
@TableName(value = "material_category", autoResultMap = true)
public class MaterialCategory {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 0=根 */
    private Long parentId;
    private String name;
    private String code;
    private Integer level;
    /** 物化路径 /1/5/ */
    private String path;
    private String unit;
    private BigDecimal safeStock;
    private Integer sort;
    @TableField(typeHandler = JsonbTypeHandler.class)
    private JsonNode ext;
    /** 逻辑删除 0/1 */
    @TableLogic
    private Integer deleted;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
