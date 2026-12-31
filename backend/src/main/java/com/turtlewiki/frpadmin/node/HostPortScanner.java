package com.turtlewiki.frpadmin.node;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本机（平台所在服务器）TCP 监听端口快照。
 * 优先使用 ss 获取端口和进程信息；不可用时回退读取 /proc/net/tcp*。
 */
@Slf4j
@Service
public class HostPortScanner {

    private static final Pattern PROCESS_NAME = Pattern.compile("\\(\"([^\"]+)\"");
    private static final Pattern PID_PATTERN = Pattern.compile("pid=(\\d+)");

    public List<HostPort> scan() {
        Map<Integer, HostPort> byPort = new TreeMap<>();
        boolean scanned = scanWithSs(byPort);
        if (!scanned) {
            byPort.clear();
            scanProc(byPort);
        }
        return new ArrayList<>(byPort.values());
    }

    public Map<Integer, HostPort> scanMap() {
        Map<Integer, HostPort> result = new HashMap<>();
        for (HostPort port : scan()) {
            result.put(port.port(), port);
        }
        return result;
    }

    private boolean scanWithSs(Map<Integer, HostPort> byPort) {
        Process process = null;
        try {
            process = new ProcessBuilder("ss", "-lntnp")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(3, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            if (process.exitValue() != 0) {
                return false;
            }
            boolean parsed = false;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("State")) {
                    continue;
                }
                String[] parts = trimmed.split("\\s+");
                if (parts.length < 5 || !"LISTEN".equals(parts[0])) {
                    continue;
                }
                String local = parts[3];
                int colon = local.lastIndexOf(':');
                if (colon < 0) {
                    continue;
                }
                int port;
                try {
                    port = Integer.parseInt(local.substring(colon + 1));
                } catch (NumberFormatException e) {
                    continue;
                }
                String address = local.substring(0, colon);
                int interfaceIndex = address.indexOf('%');
                if (interfaceIndex >= 0) {
                    address = address.substring(0, interfaceIndex);
                }
                String processName = null;
                Integer pid = null;
                if (parts.length >= 6) {
                    String processColumn = String.join(" ", java.util.Arrays.copyOfRange(parts, 5, parts.length));
                    Matcher nameMatcher = PROCESS_NAME.matcher(processColumn);
                    if (nameMatcher.find()) {
                        processName = nameMatcher.group(1);
                    }
                    Matcher pidMatcher = PID_PATTERN.matcher(processColumn);
                    if (pidMatcher.find()) {
                        try {
                            pid = Integer.parseInt(pidMatcher.group(1));
                        } catch (NumberFormatException ignored) {
                            // ignore
                        }
                    }
                }
                add(byPort, port, address, processName, pid);
                parsed = true;
            }
            return parsed;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.debug("ss scan unavailable: {}", e.getMessage());
            return false;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private void scanProc(Map<Integer, HostPort> byPort) {
        scanProcFile(Path.of("/proc/net/tcp"), byPort, false);
        scanProcFile(Path.of("/proc/net/tcp6"), byPort, true);
    }

    private void scanProcFile(Path path, Map<Integer, HostPort> byPort, boolean ipv6) {
        if (!Files.isReadable(path)) {
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            boolean header = true;
            while ((line = reader.readLine()) != null) {
                if (header) {
                    header = false;
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String[] parts = trimmed.split("\\s+");
                if (parts.length < 4 || !"0A".equalsIgnoreCase(parts[3])) {
                    continue;
                }
                String[] local = parts[1].split(":");
                if (local.length != 2) {
                    continue;
                }
                int port;
                try {
                    port = Integer.parseInt(local[1], 16);
                } catch (NumberFormatException e) {
                    continue;
                }
                String address = ipv6 ? decodeIPv6(local[0]) : decodeIPv4(local[0]);
                add(byPort, port, address, null, null);
            }
        } catch (IOException e) {
            log.debug("read {} failed: {}", path, e.getMessage());
        }
    }

    private String decodeIPv4(String hex) {
        if (hex == null || hex.length() != 8) {
            return hex;
        }
        try {
            long value = Long.parseLong(hex, 16);
            return ((value & 0xff) + "." + ((value >> 8) & 0xff) + "."
                    + ((value >> 16) & 0xff) + "." + ((value >> 24) & 0xff));
        } catch (NumberFormatException e) {
            return hex;
        }
    }

    private String decodeIPv6(String hex) {
        if (hex == null) {
            return "::";
        }
        if (hex.chars().allMatch(ch -> ch == '0')) {
            return "::";
        }
        return "IPv6";
    }

    private void add(Map<Integer, HostPort> byPort, int port, String address,
                     String processName, Integer pid) {
        HostPort existing = byPort.get(port);
        if (existing == null) {
            byPort.put(port, new HostPort(port, address, processName, pid));
            return;
        }
        String addresses = existing.address() == null ? "" : existing.address();
        if (address != null && !address.isEmpty()
                && !java.util.Arrays.asList(addresses.split(", ")).contains(address)) {
            addresses = addresses.isEmpty() ? address : addresses + ", " + address;
        }
        String finalProcess = existing.process() != null ? existing.process() : processName;
        Integer finalPid = existing.pid() != null ? existing.pid() : pid;
        byPort.put(port, new HostPort(port, addresses, finalProcess, finalPid));
    }

    public record HostPort(int port, String address, String process, Integer pid) {
    }
}
