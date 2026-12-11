package com.turtlewiki.frpadmin.tunnel;

import com.turtlewiki.frpadmin.common.ApiResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tunnels")
@RequiredArgsConstructor
public class TunnelController {

    private final TunnelService tunnelService;

    @GetMapping
    public ApiResult<List<TunnelDtos.Response>> list(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long clientId,
            @RequestParam(required = false) String keyword) {
        return ApiResult.ok(tunnelService.list(type, status, clientId, keyword));
    }

    @PostMapping
    public ApiResult<TunnelDtos.Response> create(@Valid @RequestBody TunnelDtos.CreateRequest request) {
        return ApiResult.ok(tunnelService.create(request));
    }

    @GetMapping("/{id}")
    public ApiResult<TunnelDtos.Response> get(@PathVariable Long id) {
        return ApiResult.ok(tunnelService.get(id));
    }

    @PutMapping("/{id}")
    public ApiResult<TunnelDtos.Response> update(@PathVariable Long id,
                                                 @Valid @RequestBody TunnelDtos.UpdateRequest request) {
        return ApiResult.ok(tunnelService.update(id, request));
    }

    @PutMapping("/{id}/status")
    public ApiResult<Void> updateStatus(@PathVariable Long id,
                                        @Valid @RequestBody TunnelDtos.StatusRequest request) {
        tunnelService.updateStatus(id, request);
        return ApiResult.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        tunnelService.delete(id);
        return ApiResult.ok();
    }

    @GetMapping("/check-subdomain")
    public ApiResult<TunnelDtos.CheckSubdomainResponse> checkSubdomain(
            @RequestParam Long nodeId,
            @RequestParam(required = false) String subdomain) {
        return ApiResult.ok(tunnelService.checkSubdomain(nodeId, subdomain));
    }

    @GetMapping("/next-port")
    public ApiResult<TunnelDtos.NextPortResponse> nextPort(@RequestParam Long nodeId) {
        return ApiResult.ok(tunnelService.nextPort(nodeId));
    }

    @GetMapping("/{id}/traffic")
    public ApiResult<List<TunnelDtos.TrafficPoint>> traffic(
            @PathVariable Long id,
            @RequestParam(defaultValue = "24h") String range) {
        return ApiResult.ok(tunnelService.traffic(id, range));
    }
}
