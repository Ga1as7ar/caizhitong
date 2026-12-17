package com.caizhitong.module.stock.query;

import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.api.R;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.DocVO;
import com.caizhitong.module.stock.dto.StockQueries;
import com.caizhitong.module.stock.dto.TxnVO;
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

@Tag(name = "单据与流水")
@RestController
@RequestMapping("/api/v1/stock")
@RequiredArgsConstructor
public class StockDocumentController {
    private final StockQueryService queryService;

    @Operation(summary = "单据分页(学生强制本人)")
    @GetMapping("/documents")
    @PreAuthorize("hasRole('STUDENT')")
    public R<PageResult<DocVO>> documents(@Valid StockQueries.DocQuery q) {
        return R.ok(queryService.docs(q, SecurityUtils.currentUser()));
    }

    @Operation(summary = "单据详情(学生仅本人)")
    @GetMapping("/documents/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public R<DocDetailVO> document(@PathVariable Long id) {
        return R.ok(queryService.docDetail(id, SecurityUtils.currentUser()));
    }

    @Operation(summary = "库存流水: 谁/何时/领多少/用于什么(学生强制本人)")
    @GetMapping("/transactions")
    @PreAuthorize("hasRole('STUDENT')")
    public R<PageResult<TxnVO>> transactions(@Valid StockQueries.TxnQuery q) {
        return R.ok(queryService.transactions(q, SecurityUtils.currentUser()));
    }

    @Operation(summary = "我的可归还领用事务")
    @GetMapping("/returnable")
    @PreAuthorize("hasRole('STUDENT')")
    public R<PageResult<TxnVO>> returnable(@Valid StockQueries.KeywordQuery q) {
        return R.ok(queryService.returnable(q, SecurityUtils.currentUser()));
    }
}
