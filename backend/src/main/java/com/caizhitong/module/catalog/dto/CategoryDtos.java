package com.caizhitong.module.catalog.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 类目 DTO(docs/API.md §3)。 */
public final class CategoryDtos {
    private CategoryDtos() {
    }

    /** 新建/修改类目。parentId=0 表示根类目; 修改时改 parentId 即移动(禁止移到自身子树)。 */
    public record CategoryReq(
            @NotNull(message = "parentId 不能为空") @Min(value = 0, message = "parentId 无效") Long parentId,
            @NotBlank(message = "类目名称不能为空") @Size(max = 64) String name,
            @Size(max = 32) String code,
            @Size(max = 16) String unit,
            @DecimalMin(value = "0", message = "安全库存不能为负") @Digits(integer = 11, fraction = 3) BigDecimal safeStock,
            Integer sort) {
    }

    /**
     * 类目树节点。itemCount = 该类目及其全部子孙类目下的材料数(未删除)。
     * 实例在构建完成后放入缓存共享, 之后只读。
     */
    @Getter
    public static class CategoryNode {
        private final Long id;
        private final Long parentId;
        private final String name;
        private final String code;
        private final Integer level;
        private final String unit;
        private final BigDecimal safeStock;
        private final Integer sort;
        private long itemCount;
        private final List<CategoryNode> children = new ArrayList<>();
        @JsonIgnore
        private final String path;
        @JsonIgnore
        private final OffsetDateTime createdAt;
        @JsonIgnore
        private final OffsetDateTime updatedAt;
        /** 名称路径 "化学试剂/有机溶剂"(不序列化到树, 供详情/导入使用) */
        @JsonIgnore
        private String fullName;

        public CategoryNode(Long id, Long parentId, String name, String code, Integer level, String unit,
                            BigDecimal safeStock, Integer sort, String path,
                            OffsetDateTime createdAt, OffsetDateTime updatedAt) {
            this.id = id;
            this.parentId = parentId;
            this.name = name;
            this.code = code;
            this.level = level;
            this.unit = unit;
            this.safeStock = safeStock;
            this.sort = sort;
            this.path = path;
            this.createdAt = createdAt;
            this.updatedAt = updatedAt;
        }

        void addItemCount(long n) {
            this.itemCount += n;
        }

        void setFullName(String fullName) {
            this.fullName = fullName;
        }

        /** 仅供 CategoryTree 构建期间调用。 */
        public static void accumulate(CategoryNode node, long n) {
            node.addItemCount(n);
        }

        public static void fullName(CategoryNode node, String name) {
            node.setFullName(name);
        }
    }

    /** 类目详情。 */
    public record CategoryVO(Long id, Long parentId, String name, String code, Integer level, String path,
                             String fullName, String unit, BigDecimal safeStock, Integer sort, long itemCount,
                             int childCount, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        public static CategoryVO of(CategoryNode n) {
            return new CategoryVO(n.getId(), n.getParentId(), n.getName(), n.getCode(), n.getLevel(), n.getPath(),
                    n.getFullName(), n.getUnit(), n.getSafeStock(), n.getSort(), n.getItemCount(),
                    n.getChildren().size(), n.getCreatedAt(), n.getUpdatedAt());
        }
    }
}
