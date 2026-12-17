package com.caizhitong.module.catalog.dto;

import com.caizhitong.common.api.PageQuery;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.beans.BeanUtils;

import java.math.BigDecimal;
import java.util.List;

/** 材料 DTO(docs/API.md §4)。 */
public final class ItemDtos {
    private ItemDtos() {
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class ItemQuery extends PageQuery {
        /** 匹配 名称/编码/品牌/型号(不区分大小写) */
        private String keyword;
        /** 含子树 */
        private Long categoryId;
        /** true = 仅低于安全库存; 其它值不过滤 */
        private Boolean lowStock;
        private Boolean enabled;
    }

    /** 新建/修改材料。totalStock 不在此 DTO 中, 只能由库存业务维护。 */
    public record ItemReq(
            @NotNull(message = "类目不能为空") Long categoryId,
            @Size(max = 32) @Pattern(regexp = "^[A-Za-z0-9_\\-.]*$", message = "物料编码仅支持字母数字及 _-.") String code,
            @NotBlank(message = "名称不能为空") @Size(max = 128) String name,
            @Size(max = 64) String brand,
            @Size(max = 128) String model,
            @Size(max = 256) String spec,
            @NotBlank(message = "单位不能为空") @Size(max = 16) String unit,
            @NotNull(message = "单价不能为空") @DecimalMin(value = "0", message = "单价不能为负")
            @Digits(integer = 12, fraction = 2, message = "单价最多 2 位小数") BigDecimal unitPrice,
            @DecimalMin(value = "0", message = "安全库存不能为负")
            @Digits(integer = 11, fraction = 3, message = "安全库存最多 3 位小数") BigDecimal safeStock,
            @Size(max = 64) String location,
            Long supplierId,
            Long imageFileId,
            Long manualFileId,
            Boolean hazardous,
            Boolean enabled,
            JsonNode ext) {
    }

    /** 材料详情 = ItemVO + 全部批次。 */
    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class ItemDetailVO extends ItemVO {
        private List<BatchVO> batches;

        public static ItemDetailVO of(ItemVO vo, List<BatchVO> batches) {
            ItemDetailVO d = new ItemDetailVO();
            BeanUtils.copyProperties(vo, d);
            d.setBatches(batches);
            return d;
        }
    }
}
