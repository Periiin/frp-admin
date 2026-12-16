package com.turtlewiki.frpadmin.ops;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/system")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class OpsController {

    private final SystemCertService certService;
    private final SystemMonitorService monitorService;
    private final AuditService auditService;

    @GetMapping("/status")
    public ApiResult<OpsDtos.SystemStatus> status() {
        return ApiResult.ok(new OpsDtos.SystemStatus(
                monitorService.diskStatus(),
                certService.status(false)));
    }

    @PostMapping("/cert/renew")
    public ApiResult<OpsDtos.SystemCertStatus> renewCert() {
        auditService.log("SYSTEM_CERT_RENEW", "SYSTEM", 0L, Map.of());
        return ApiResult.ok(certService.renew());
    }
}
