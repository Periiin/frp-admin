package com.turtlewiki.frpadmin.domain;

import com.turtlewiki.frpadmin.common.ApiResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class CustomDomainController {

    private final CustomDomainService domainService;

    @GetMapping("/tunnels/{tunnelId}/domains")
    public ApiResult<List<DomainDtos.Response>> list(@PathVariable Long tunnelId) {
        return ApiResult.ok(domainService.list(tunnelId));
    }

    @PostMapping("/tunnels/{tunnelId}/domains")
    public ApiResult<DomainDtos.Response> add(@PathVariable Long tunnelId,
                                              @Valid @RequestBody DomainDtos.CreateRequest request) {
        return ApiResult.ok(domainService.add(tunnelId, request.domain()));
    }

    @PostMapping("/domains/{id}/verify")
    public ApiResult<DomainDtos.VerifyResponse> verify(@PathVariable Long id) {
        return ApiResult.ok(domainService.verify(id));
    }

    @PostMapping("/domains/{id}/issue-cert")
    public ApiResult<DomainDtos.Response> issueCert(@PathVariable Long id) {
        return ApiResult.ok(domainService.requestCert(id));
    }

    @DeleteMapping("/domains/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        domainService.delete(id);
        return ApiResult.ok();
    }
}
