package com.turtlewiki.frpadmin.alert;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/alert-settings")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class AlertSettingsController {

    private final AlertSettingsService settingsService;
    private final AlertNotifier notifier;
    private final AuditService auditService;

    @GetMapping
    public ApiResult<AlertSettingsDtos.Response> get() {
        return ApiResult.ok(settingsService.get());
    }

    @PutMapping
    public ApiResult<Void> update(@RequestBody AlertSettingsDtos.Request request) {
        settingsService.update(request);
        auditService.log("ALERT_SETTINGS_UPDATE", "SETTINGS", null, Map.of());
        return ApiResult.ok();
    }

    @PostMapping("/test")
    public ApiResult<AlertDtos.TestResponse> test() {
        auditService.log("ALERT_TEST", "SETTINGS", null, Map.of());
        return ApiResult.ok(new AlertDtos.TestResponse(notifier.test()));
    }
}
