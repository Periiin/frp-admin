package com.turtlewiki.frpadmin.dashboard;

import com.turtlewiki.frpadmin.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping("/overview")
    public ApiResult<DashboardService.Overview> overview() {
        return ApiResult.ok(dashboardService.overview());
    }

    @GetMapping("/traffic")
    public ApiResult<List<DashboardService.TrafficPoint>> traffic(
            @RequestParam(defaultValue = "7") int days) {
        return ApiResult.ok(dashboardService.traffic(days));
    }
}
