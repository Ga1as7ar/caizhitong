package com.caizhitong.module.stock.scan;

import com.caizhitong.common.api.R;
import com.caizhitong.module.stock.dto.ScanResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "扫码解析")
@RestController
@RequestMapping("/api/v1/scan")
@RequiredArgsConstructor
public class ScanController {
    private final ScanService scanService;

    @Operation(summary = "解析二维码/条码 → 批次或材料 + FEFO 可用批次")
    @GetMapping("/resolve")
    @PreAuthorize("hasRole('GUEST')")
    public R<ScanResultVO> resolve(@RequestParam String code) {
        return R.ok(scanService.resolve(code));
    }
}
