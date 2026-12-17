package com.caizhitong.module.dashboard;

import com.caizhitong.common.api.R;
import com.caizhitong.module.dashboard.DashboardVOs.CategoryShare;
import com.caizhitong.module.dashboard.DashboardVOs.MyDashboard;
import com.caizhitong.module.dashboard.DashboardVOs.OverviewVO;
import com.caizhitong.module.dashboard.DashboardVOs.TopItem;
import com.caizhitong.module.dashboard.DashboardVOs.TrendPoint;
import com.caizhitong.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** §19 仪表盘。 */
@Tag(name = "仪表盘")
@RestController
@RequestMapping("/api/v1/dashboard")
@PreAuthorize("hasRole('STUDENT')")
@RequiredArgsConstructor
public class DashboardController {
    private final DashboardService service;

    @Operation(summary = "总览(缓存 30s)")
    @GetMapping("/overview")
    public R<OverviewVO> overview() {
        return R.ok(service.overview());
    }

    @Operation(summary = "每日出入库趋势")
    @GetMapping("/trend")
    public R<List<TrendPoint>> trend(@RequestParam(defaultValue = "30") int days) {
        return R.ok(service.trend(days));
    }

    @Operation(summary = "领用 Top N")
    @GetMapping("/top-items")
    public R<List<TopItem>> top(@RequestParam(defaultValue = "30") int days, @RequestParam(defaultValue = "10") int limit) {
        return R.ok(service.topItems(days, limit));
    }

    @Operation(summary = "库存金额按一级类目占比")
    @GetMapping("/category-share")
    public R<List<CategoryShare>> categoryShare() {
        return R.ok(service.categoryShare());
    }

    @Operation(summary = "个人看板")
    @GetMapping("/my")
    public R<MyDashboard> my() {
        return R.ok(service.my(SecurityUtils.currentUserId()));
    }
}
