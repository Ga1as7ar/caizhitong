package com.caizhitong.common.api;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/** 通用分页查询参数, 作为查询 DTO 的父类使用 (?page=1&size=20)。 */
@Data
public class PageQuery {
    @Min(1)
    private long page = 1;
    @Min(1)
    @Max(500)
    private long size = 20;

    public <T> Page<T> toPage() {
        return Page.of(page, size);
    }
}
