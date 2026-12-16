package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class FrpcBinaryService {

    private static final Set<String> SUPPORTED_ARCH = Set.of("amd64", "arm64", "arm");
    private static final Set<String> SUPPORTED_OS = Set.of("linux", "windows");
    private static final Pattern VERSION_PATTERN =
            Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._-]{0,31}$");
    private static final Pattern NAME_PATTERN =
            Pattern.compile("^frpc-(\\d[0-9A-Za-z._-]*?)-(?:(windows)-)?(amd64|arm64|arm)(\\.exe)?$");
    private static final Pattern ARCH_PATTERN =
            Pattern.compile("(?:^|[-_])(amd64|arm64|arm)(?:\\.exe)?$");
    private static final long MAX_UPLOAD_BYTES = 64L * 1024 * 1024;

    private final AppProperties properties;
    private final SettingsService settingsService;

    private final Map<Path, HashCache> hashCache = new ConcurrentHashMap<>();

    public Path resolve(String arch) {
        return resolve(arch, "linux");
    }

    public Path resolve(String arch, String os) {
        String normalizedArch = normalizeArch(arch);
        String normalizedOs = normalizeOs(os);
        String version = settingsService.get(SettingsService.FRPC_VERSION, "0.63.0");
        Path dir = binaryDir();
        List<String> candidates = new ArrayList<>();
        String recommended = canonicalFilename(version, normalizedOs, normalizedArch);
        candidates.add(recommended);
        if ("windows".equals(normalizedOs)) {
            candidates.add("frpc-" + version + "-" + normalizedArch + ".exe");
            candidates.add("frpc-windows-" + normalizedArch + ".exe");
            candidates.add("frpc-" + normalizedArch + ".exe");
        } else {
            candidates.add("frpc-" + normalizedArch);
            candidates.add("frpc");
        }
        for (String candidate : candidates) {
            Path path = dir.resolve(candidate);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        throw new BizException(404, "平台尚未缓存 " + normalizedOs
                + " 版 frpc 二进制，请管理员上传 " + recommended);
    }

    public BinaryMeta meta(String arch, String os) {
        Path path = resolve(arch, os);
        try {
            return new BinaryMeta(path.getFileName().toString(), Files.size(path), sha256(path));
        } catch (IOException e) {
            throw new BizException(500, "读取 frpc 二进制失败：" + e.getMessage());
        }
    }

    public String sha256(Path path) {
        try {
            long size = Files.size(path);
            long modified = Files.getLastModifiedTime(path).toMillis();
            Path key = path.toAbsolutePath().normalize();
            HashCache cached = hashCache.get(key);
            if (cached != null && cached.size() == size && cached.modified() == modified) {
                return cached.sha256();
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(path)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            String hex = HexFormat.of().formatHex(digest.digest());
            hashCache.put(key, new HashCache(size, modified, hex));
            return hex;
        } catch (Exception e) {
            throw new BizException(500, "计算 frpc 二进制 SHA-256 失败：" + e.getMessage());
        }
    }

    public List<BinaryInfo> list() {
        Path dir = binaryDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> isBinaryName(path.getFileName().toString()))
                    .map(this::toInfo)
                    .sorted(Comparator.comparing(BinaryInfo::filename))
                    .toList();
        } catch (IOException e) {
            throw new BizException(500, "读取 frpc 二进制目录失败：" + e.getMessage());
        }
    }

    public BinaryInfo upload(MultipartFile file, String os, String arch, String version) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择 frpc 二进制文件");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new BizException(400, "文件不能超过 64MB");
        }
        String normalizedOs = normalizeOs(os);
        String normalizedArch = normalizeArch(arch);
        String normalizedVersion = StringUtils.hasText(version)
                ? version.trim()
                : settingsService.get(SettingsService.FRPC_VERSION, "0.63.0");
        if (!VERSION_PATTERN.matcher(normalizedVersion).matches()) {
            throw new BizException(400, "版本号不合法");
        }
        validateMagic(file, normalizedOs);

        Path dir = binaryDir();
        Path temp = null;
        try {
            Files.createDirectories(dir);
            temp = Files.createTempFile(dir, ".upload-", ".tmp");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            setBinaryPermissions(temp, normalizedOs);
            String filename = canonicalFilename(normalizedVersion, normalizedOs, normalizedArch);
            Path target = dir.resolve(filename);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            hashCache.remove(target.toAbsolutePath().normalize());
            temp = null;
            return toInfo(target);
        } catch (IOException e) {
            throw new BizException(500, "保存 frpc 二进制失败：" + e.getMessage());
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
    }

    public void delete(String filename) {
        if (!isBinaryName(filename)) {
            throw new BizException(400, "文件名不合法");
        }
        Path dir = binaryDir();
        Path path = dir.resolve(filename).normalize();
        if (!path.startsWith(dir) || !Files.isRegularFile(path)) {
            throw new BizException(404, "二进制文件不存在");
        }
        try {
            Files.delete(path);
            hashCache.remove(path.toAbsolutePath().normalize());
        } catch (IOException e) {
            throw new BizException(500, "删除二进制失败：" + e.getMessage());
        }
    }

    public String canonicalFilename(String version, String os, String arch) {
        if ("windows".equals(os)) {
            return "frpc-" + version + "-windows-" + arch + ".exe";
        }
        return "frpc-" + version + "-" + arch;
    }

    private BinaryInfo toInfo(Path path) {
        String filename = path.getFileName().toString();
        String lower = filename.toLowerCase(Locale.ROOT);
        String os = lower.endsWith(".exe") || lower.contains("-windows-") ? "windows" : "linux";
        String arch = "";
        Matcher archMatcher = ARCH_PATTERN.matcher(lower);
        if (archMatcher.find()) {
            arch = archMatcher.group(1);
        }
        String version = "unknown";
        Matcher nameMatcher = NAME_PATTERN.matcher(filename);
        if (nameMatcher.matches()) {
            version = nameMatcher.group(1);
        }
        String currentVersion = settingsService.get(SettingsService.FRPC_VERSION, "0.63.0");
        boolean current = !arch.isEmpty() && version.equals(currentVersion)
                && filename.equals(canonicalFilename(version, os, arch));
        try {
            return new BinaryInfo(filename, os, arch, version,
                    Files.size(path), Files.getLastModifiedTime(path).toMillis(),
                    sha256(path), current);
        } catch (IOException e) {
            return new BinaryInfo(filename, os, arch, version, 0L, 0L, "", current);
        }
    }

    private boolean isBinaryName(String filename) {
        return StringUtils.hasText(filename)
                && filename.length() <= 128
                && filename.startsWith("frpc")
                && !filename.contains("/")
                && !filename.contains("\\");
    }

    private void validateMagic(MultipartFile file, String os) {
        byte[] header = new byte[4];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.read(header);
        } catch (IOException e) {
            throw new BizException(400, "读取上传文件失败：" + e.getMessage());
        }
        if ("windows".equals(os)) {
            if (read < 2 || header[0] != 'M' || header[1] != 'Z') {
                throw new BizException(400, "文件不是 Windows PE 可执行文件（缺少 MZ 头）");
            }
        } else {
            if (read < 4 || header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F') {
                throw new BizException(400, "文件不是 Linux ELF 可执行文件（缺少 ELF 头）");
            }
        }
    }

    private void setBinaryPermissions(Path path, String os) {
        try {
            Files.setPosixFilePermissions(path,
                    PosixFilePermissions.fromString("windows".equals(os) ? "rw-r--r--" : "rwxr-xr-x"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // 非 POSIX 文件系统或权限设置失败
        }
    }

    private Path binaryDir() {
        return Path.of(properties.getFrpcBinDir()).toAbsolutePath().normalize();
    }

    private String normalizeArch(String arch) {
        String value = arch == null ? "" : arch.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_ARCH.contains(value)) {
            throw new BizException(400, "不支持的架构：" + arch);
        }
        return value;
    }

    private String normalizeOs(String os) {
        String value = StringUtils.hasText(os) ? os.trim().toLowerCase(Locale.ROOT) : "linux";
        if (!SUPPORTED_OS.contains(value)) {
            throw new BizException(400, "不支持的系统：" + os);
        }
        return value;
    }

    private record HashCache(long size, long modified, String sha256) {
    }

    public record BinaryMeta(String filename, long size, String sha256) {
    }

    public record BinaryInfo(
            String filename,
            String os,
            String arch,
            String version,
            long size,
            long updatedAt,
            String sha256,
            boolean current) {
    }
}
