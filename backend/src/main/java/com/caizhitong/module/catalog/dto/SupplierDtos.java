package com.caizhitong.module.catalog.dto;

import com.caizhitong.common.api.PageQuery;
import com.caizhitong.domain.entity.Supplier;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 供应商 DTO(docs/API.md §5)。 */
public final class SupplierDtos {
    private SupplierDtos() {
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class SupplierQuery extends PageQuery {
        private String keyword;
    }

    public record SupplierReq(
            @NotBlank(message = "供应商名称不能为空") @Size(max = 128) String name,
            @Size(max = 64) String contact,
            @Size(max = 32) String phone,
            @Email(message = "邮箱格式错误") @Size(max = 128) String email,
            @Size(max = 256) String address,
            @Size(max = 512) String remark) {
    }

    public record SupplierVO(Long id, String name, String contact, String phone, String email, String address,
                             String remark) {
        public static SupplierVO from(Supplier s) {
            return new SupplierVO(s.getId(), s.getName(), s.getContact(), s.getPhone(), s.getEmail(),
                    s.getAddress(), s.getRemark());
        }
    }

    public record SupplierOption(Long id, String name) {
    }
}
