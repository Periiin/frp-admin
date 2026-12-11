package com.turtlewiki.frpadmin.node;

import cn.dev33.satoken.annotation.SaCheckRole;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class PortPoolController {

    private final PortPoolService portPoolService;

    @GetMapping("/nodes/{nodeId}/port-pools")
    public ApiResult<List<PortPoolDtos.Response>> list(@PathVariable Long nodeId) {
        return ApiResult.ok(portPoolService.listByNode(nodeId));
    }

    @PostMapping("/nodes/{nodeId}/port-pools")
    public ApiResult<PortPoolDtos.Response> create(@PathVariable Long nodeId,
                                                   @Valid @RequestBody PortPoolDtos.Request request) {
        return ApiResult.ok(portPoolService.create(nodeId, request));
    }

    @PutMapping("/port-pools/{id}")
    public ApiResult<PortPoolDtos.Response> update(@PathVariable Long id,
                                                   @Valid @RequestBody PortPoolDtos.Request request) {
        return ApiResult.ok(portPoolService.update(id, request));
    }

    @DeleteMapping("/port-pools/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        portPoolService.delete(id);
        return ApiResult.ok();
    }

    @GetMapping("/nodes/{nodeId}/ports/usage")
    public ApiResult<PortPoolDtos.UsageResponse> usage(@PathVariable Long nodeId) {
        return ApiResult.ok(portPoolService.usage(nodeId));
    }
}
