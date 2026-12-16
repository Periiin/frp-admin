package com.turtlewiki.frpadmin.client;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.common.ApiResult;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.common.ClientIpUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentController {

    private final AgentTokenService tokenService;
    private final FrpcConfigService configService;
    private final FrpcBinaryService binaryService;
    private final FrpClientMapper clientMapper;

    @GetMapping(value = "/config", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> config(HttpServletRequest request) {
        FrpClient client = authenticate(request);
        String content = configService.render(client);
        String etag = sha256(content);
        touch(client, request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(etag)
                .contentType(MediaType.parseMediaType("application/toml; charset=UTF-8"))
                .body(content);
    }

    @GetMapping("/frpc-bin/meta")
    public ApiResult<FrpcBinaryService.BinaryMeta> binaryMeta(@RequestParam String arch,
                                                              @RequestParam(defaultValue = "linux") String os,
                                                              HttpServletRequest request) {
        authenticate(request);
        return ApiResult.ok(binaryService.meta(arch, os));
    }

    @GetMapping("/frpc-bin")
    public ResponseEntity<Resource> binary(@RequestParam String arch,
                                           @RequestParam(defaultValue = "linux") String os,
                                           HttpServletRequest request) {
        authenticate(request);
        Path path = binaryService.resolve(arch, os);
        String sha256 = binaryService.sha256(path);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(path.toFile().length())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + path.getFileName() + "\"")
                .header("X-Checksum-Sha256", sha256)
                .body(new FileSystemResource(path));
    }

    @PostMapping("/report")
    public ApiResult<Void> report(@RequestParam String status,
                                  @RequestParam(required = false) String message,
                                  @RequestParam(required = false) String version,
                                  HttpServletRequest request) {
        FrpClient client = authenticate(request);
        String detail = status + (StringUtils.hasText(message) ? ": " + message : "");
        long now = System.currentTimeMillis();
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, client.getId())
                .set(FrpClient::getAgentMessage, truncate(detail, 255))
                .set(FrpClient::getAgentAppliedAt, now)
                .set(StringUtils.hasText(version), FrpClient::getVersion, truncate(version, 64))
                .set(FrpClient::getLastSeenAt, now)
                .set(FrpClient::getLastSeenIp, ClientIpUtil.getIp(request))
                .set(FrpClient::getUpdatedAt, now));
        return ApiResult.ok();
    }

    private FrpClient authenticate(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BizException(401, "缺少 Agent Token");
        }
        return tokenService.resolve(header.substring("Bearer ".length()).trim());
    }

    private void touch(FrpClient client, HttpServletRequest request) {
        long now = System.currentTimeMillis();
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, client.getId())
                .set(FrpClient::getLastSeenAt, now)
                .set(FrpClient::getLastSeenIp, ClientIpUtil.getIp(request))
                .set(FrpClient::getUpdatedAt, now));
    }

    private String sha256(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
