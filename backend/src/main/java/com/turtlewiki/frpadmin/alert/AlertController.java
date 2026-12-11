package com.turtlewiki.frpadmin.alert;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import com.turtlewiki.frpadmin.common.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/alerts")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class AlertController {

    private final AlertService alertService;
    private final AuditService auditService;

    @GetMapping
    public ApiResult<PageResult<AlertDtos.EventResponse>> page(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type) {
        return ApiResult.ok(alertService.page(status, type, page, size));
    }

    @GetMapping("/summary")
    public ApiResult<AlertDtos.Summary> summary() {
        return ApiResult.ok(new AlertDtos.Summary(alertService.countOpen()));
    }

    @PutMapping("/{id}/resolve")
    public ApiResult<Void> resolve(@PathVariable Long id) {
        alertService.resolveById(id);
        auditService.log("ALERT_RESOLVE", "ALERT", id, Map.of());
        return ApiResult.ok();
    }
}
