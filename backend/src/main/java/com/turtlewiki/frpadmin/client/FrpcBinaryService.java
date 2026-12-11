package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class FrpcBinaryService {

    private static final Set<String> SUPPORTED_ARCH = Set.of("amd64", "arm64", "arm");

    private final AppProperties properties;
    private final SettingsService settingsService;

    public Path resolve(String arch) {
        if (!SUPPORTED_ARCH.contains(arch)) {
            throw new BizException(400, "不支持的架构：" + arch);
        }
        String version = settingsService.get(SettingsService.FRPC_VERSION, "0.63.0");
        Path dir = Path.of(properties.getFrpcBinDir());
        List<String> candidates = List.of(
                "frpc-" + version + "-" + arch,
                "frpc-" + arch,
                "frpc");
        for (String candidate : candidates) {
            Path path = dir.resolve(candidate);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        throw new BizException(404, "平台尚未缓存 frpc 二进制，请管理员将 frpc-"
                + version + "-" + arch + " 放到 " + dir.toAbsolutePath());
    }
}
