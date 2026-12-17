package com.caizhitong.module.stock.stocktake;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.common.audit.AuditLog;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.dto.StocktakeDetailVO;
import com.caizhitong.module.stock.dto.StocktakeLineVO;
import com.caizhitong.module.stock.dto.StocktakeReqs;
import com.caizhitong.module.stock.dto.StocktakeVO;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "盘点")
@RestController
@RequestMapping("/api/v1/stocktakes")
@RequiredArgsConstructor
@PreAuthorize("hasRole('LAB_ADMIN')")
public class StocktakeController {
    private final StocktakeService service;

    @Operation(summary = "盘点单分页")
    @GetMapping
    public R<PageResult<StocktakeVO>> page(@Valid StockQueries.StatusQuery q) {
        return R.ok(service.page(q));
    }

    @Operation(summary = "创建盘点单(快照范围内 ACTIVE 批次)")
    @PostMapping
    @AuditLog(module = "STOCK", action = "STOCKTAKE_CREATE")
    public R<StocktakeDetailVO> create(@Valid @RequestBody StocktakeReqs.Create req) {
        return R.ok(service.create(req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "盘点单详情")
    @GetMapping("/{id}")
    public R<StocktakeDetailVO> detail(@PathVariable Long id) {
        return R.ok(service.detail(id));
    }

    @Operation(summary = "录入实盘数")
    @PutMapping("/{id}/lines/{lineId}")
    @AuditLog(module = "STOCK", action = "STOCKTAKE_LINE")
    public R<StocktakeLineVO> updateLine(@PathVariable Long id, @PathVariable Long lineId,
                                         @Valid @RequestBody StocktakeReqs.LineUpdate req) {
        return R.ok(service.updateLine(id, lineId, req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "扫码录入实盘数")
    @PostMapping("/{id}/scan")
    @AuditLog(module = "STOCK", action = "STOCKTAKE_SCAN")
    public R<StocktakeLineVO> scan(@PathVariable Long id, @Valid @RequestBody StocktakeReqs.Scan req) {
        return R.ok(service.scan(id, req, SecurityUtils.currentUser()));
    }

    @Operation(summary = "完成盘点(生成 ADJUST 单据调整差异)")
    @PostMapping("/{id}/complete")
    @AuditLog(module = "STOCK", action = "STOCKTAKE_COMPLETE")
    public R<StocktakeDetailVO> complete(@PathVariable Long id) {
        return R.ok(service.complete(id, SecurityUtils.currentUser()));
    }

    @Operation(summary = "作废盘点单")
    @PostMapping("/{id}/cancel")
    @AuditLog(module = "STOCK", action = "STOCKTAKE_CANCEL")
    public R<StocktakeDetailVO> cancel(@PathVariable Long id) {
        return R.ok(service.cancel(id));
    }
}
