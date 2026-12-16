package com.turtlewiki.frpadmin.client;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/frpc-binaries")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class FrpcBinaryController {

    private final FrpcBinaryService binaryService;
    private final AuditService auditService;

    @GetMapping
    public ApiResult<List<FrpcBinaryService.BinaryInfo>> list() {
        return ApiResult.ok(binaryService.list());
    }

    @PostMapping
    public ApiResult<FrpcBinaryService.BinaryInfo> upload(@RequestParam("file") MultipartFile file,
                                                          @RequestParam String os,
                                                          @RequestParam String arch,
                                                          @RequestParam(required = false) String version) {
        FrpcBinaryService.BinaryInfo info = binaryService.upload(file, os, arch, version);
        auditService.log("FRPC_BINARY_UPLOAD", "FRPC_BINARY", null, Map.of(
                "filename", info.filename(),
                "os", info.os(),
                "arch", info.arch(),
                "version", info.version(),
                "sha256", info.sha256()));
        return ApiResult.ok(info);
    }

    @DeleteMapping("/{filename}")
    public ApiResult<Void> delete(@PathVariable String filename) {
        binaryService.delete(filename);
        auditService.log("FRPC_BINARY_DELETE", "FRPC_BINARY", null, Map.of("filename", filename));
        return ApiResult.ok();
    }
}
