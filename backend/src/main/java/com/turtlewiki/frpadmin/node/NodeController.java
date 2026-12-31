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
import java.util.Map;

@RestController
@RequestMapping("/api/nodes")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class NodeController {

    private final NodeService nodeService;

    @GetMapping
    public ApiResult<List<NodeDtos.Response>> list() {
        return ApiResult.ok(nodeService.list());
    }

    @PostMapping
    public ApiResult<NodeDtos.CreatedResponse> create(@Valid @RequestBody NodeDtos.CreateRequest request) {
        return ApiResult.ok(nodeService.create(request));
    }

    @GetMapping("/{id}")
    public ApiResult<NodeDtos.Response> get(@PathVariable Long id) {
        return ApiResult.ok(nodeService.get(id));
    }

    @PutMapping("/{id}")
    public ApiResult<NodeDtos.Response> update(@PathVariable Long id,
                                               @Valid @RequestBody NodeDtos.UpdateRequest request) {
        return ApiResult.ok(nodeService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        nodeService.delete(id);
        return ApiResult.ok();
    }

    @PostMapping("/{id}/test")
    public ApiResult<NodeDtos.TestResponse> test(@PathVariable Long id) {
        return ApiResult.ok(nodeService.test(id));
    }

    @GetMapping("/{id}/config-preview")
    public ApiResult<Map<String, String>> preview(@PathVariable Long id) {
        return ApiResult.ok(Map.of("content", nodeService.preview(id)));
    }

    @GetMapping("/{id}/deploy-script")
    public ApiResult<NodeDtos.DeployScriptResponse> deployScript(@PathVariable Long id) {
        return ApiResult.ok(nodeService.deployScript(id));
    }

    @PostMapping("/{id}/apply")
    public ApiResult<NodeDtos.ApplyResponse> apply(@PathVariable Long id,
                                                   @Valid @RequestBody NodeDtos.ApplyRequest request) {
        return ApiResult.ok(nodeService.apply(id, request));
    }

    @GetMapping("/{id}/config-history")
    public ApiResult<List<NodeDtos.HistoryResponse>> history(@PathVariable Long id) {
        return ApiResult.ok(nodeService.history(id));
    }

    @PostMapping("/{id}/rotate-token")
    public ApiResult<NodeDtos.TokenResponse> rotateToken(@PathVariable Long id) {
        return ApiResult.ok(nodeService.rotateToken(id));
    }
}
