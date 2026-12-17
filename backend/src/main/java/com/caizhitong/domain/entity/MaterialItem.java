package com.caizhitong.domain.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.caizhitong.common.config.JsonbTypeHandler;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;

/** 具体材料 (material_item) */
@Data
@TableName(value = "material_item", autoResultMap = true)
public class MaterialItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long categoryId;
    private String code;
    private String name;
    private String brand;
    private String model;
    private String spec;
    private String unit;
    private BigDecimal unitPrice;
    /** null=继承类目 */
    private BigDecimal safeStock;
    /** 冗余总库存, 仅库存模块在事务内维护 */
    private BigDecimal totalStock;
    private String location;
    private Long supplierId;
    private Long imageFileId;
    private Long manualFileId;
    private Boolean hazardous;
    private Boolean enabled;
    @TableField(typeHandler = JsonbTypeHandler.class)
    private JsonNode ext;
    /** 乐观锁版本 */
    @Version
    private Integer version;
    /** 逻辑删除 0/1 */
    @TableLogic
    private Integer deleted;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}
