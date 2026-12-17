package com.caizhitong.module.stock.batch;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.domain.query.ViewQueryService;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.dto.TxnVO;
import com.caizhitong.module.stock.query.StockQueryService;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "库存批次")
@RestController
@RequestMapping("/api/v1/batches")
@RequiredArgsConstructor
public class BatchController {
    private final StockQueryService queryService;
    private final ViewQueryService views;

    @Operation(summary = "批次分页")
    @GetMapping
    @PreAuthorize("hasRole('GUEST')")
    public R<PageResult<BatchVO>> page(@Valid StockQueries.BatchQuery q) {
        return R.ok(queryService.batches(q));
    }

    @Operation(summary = "批次详情")
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('GUEST')")
    public R<BatchVO> get(@PathVariable Long id) {
        return R.ok(views.batch(id));
    }

    @Operation(summary = "批次流水(学生仅本人)")
    @GetMapping("/{id}/transactions")
    @PreAuthorize("hasRole('STUDENT')")
    public R<List<TxnVO>> transactions(@PathVariable Long id) {
        return R.ok(queryService.batchTransactions(id, SecurityUtils.currentUser()));
    }
}
