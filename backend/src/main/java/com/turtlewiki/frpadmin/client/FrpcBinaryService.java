package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class FrpcBinaryService {

    private static final Set<String> SUPPORTED_ARCH = Set.of("amd64", "arm64", "arm");

    private final AppProperties properties;
    private final SettingsService settingsService;

    public Path resolve(String arch) {
        return resolve(arch, "linux");
    }

    public Path resolve(String arch, String os) {
        if (arch == null || !SUPPORTED_ARCH.contains(arch)) {
            throw new BizException(400, "不支持的架构：" + arch);
        }
        String normalizedOs = StringUtils.hasText(os)
                ? os.trim().toLowerCase(Locale.ROOT) : "linux";
        if (!"linux".equals(normalizedOs) && !"windows".equals(normalizedOs)) {
            throw new BizException(400, "不支持的系统：" + os);
        }

        String version = settingsService.get(SettingsService.FRPC_VERSION, "0.63.0");
        Path dir = Path.of(properties.getFrpcBinDir());
        List<String> candidates = new ArrayList<>();
        String recommended;
        if ("windows".equals(normalizedOs)) {
            recommended = "frpc-" + version + "-windows-" + arch + ".exe";
            candidates.add(recommended);
            candidates.add("frpc-" + version + "-" + arch + ".exe");
            candidates.add("frpc-windows-" + arch + ".exe");
            candidates.add("frpc-" + arch + ".exe");
        } else {
            recommended = "frpc-" + version + "-" + arch;
            candidates.add(recommended);
            candidates.add("frpc-" + arch);
            candidates.add("frpc");
        }
        for (String candidate : candidates) {
            Path path = dir.resolve(candidate);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        throw new BizException(404, "平台尚未缓存 " + normalizedOs
                + " 版 frpc 二进制，请管理员将 " + recommended
                + " 放到 " + dir.toAbsolutePath());
    }
}
