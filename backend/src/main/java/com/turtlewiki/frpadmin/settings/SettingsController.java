package com.turtlewiki.frpadmin.settings;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.common.ApiResult;
import com.turtlewiki.frpadmin.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class SettingsController {

    private final SettingsService settingsService;

    @GetMapping
    public ApiResult<Map<String, String>> get() {
        return ApiResult.ok(settingsService.getAll());
    }

    @PutMapping
    public ApiResult<Void> update(@RequestBody Map<String, String> values) {
        settingsService.update(values);
        return ApiResult.ok();
    }

    @GetMapping("/sensitive-ports")
    public ApiResult<Map<String, List<Integer>>> sensitivePorts() {
        return ApiResult.ok(Map.of("ports", settingsService.getSensitivePorts().stream().sorted().toList()));
    }

    @PutMapping("/sensitive-ports")
    public ApiResult<Void> updateSensitivePorts(@RequestBody SensitivePortsRequest request) {
        if (request.ports() == null) {
            throw new BizException("端口列表不能为空");
        }
        LinkedHashSet<Integer> ports = new LinkedHashSet<>();
        for (Integer port : request.ports()) {
            if (port == null || port < 1 || port > 65535) {
                throw new BizException("端口必须在 1-65535 之间");
            }
            ports.add(port);
        }
        settingsService.updateSensitivePorts(ports);
        return ApiResult.ok();
    }

    public record SensitivePortsRequest(List<Integer> ports) {
    }
}
