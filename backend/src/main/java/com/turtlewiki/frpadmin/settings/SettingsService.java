package com.turtlewiki.frpadmin.settings;

import com.turtlewiki.frpadmin.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SettingsService {

    public static final String SENSITIVE_PORTS = "sensitive_ports";
    public static final String RESERVED_SUBDOMAINS = "reserved_subdomains";
    public static final String INSTALL_TOKEN_TTL_SECONDS = "install_token_ttl_seconds";
    public static final String FRPC_VERSION = "frpc_version";
    public static final String FRPC_DOWNLOAD_BASE = "frpc_download_base";

    private static final String DEFAULT_SENSITIVE_PORTS =
            "22,23,135,137,138,139,445,1433,1521,2049,3306,3389,5432,5900,6379,9200,11211,27017";
    private static final String DEFAULT_RESERVED_SUBDOMAINS =
            "www,api,admin,mail,ftp,smtp,pop,imap,ns1,ns2,frp,blog,dev,test";
    private static final String DEFAULT_INSTALL_TOKEN_TTL = "600";
    private static final String DEFAULT_FRPC_VERSION = "0.63.0";
    private static final Set<String> ALLOWED_KEYS = Set.of(
            SENSITIVE_PORTS, RESERVED_SUBDOMAINS, INSTALL_TOKEN_TTL_SECONDS, FRPC_VERSION, FRPC_DOWNLOAD_BASE);

    private final SysConfigMapper configMapper;

    public void ensureDefaults() {
        putIfAbsent(SENSITIVE_PORTS, DEFAULT_SENSITIVE_PORTS);
        putIfAbsent(RESERVED_SUBDOMAINS, DEFAULT_RESERVED_SUBDOMAINS);
        putIfAbsent(INSTALL_TOKEN_TTL_SECONDS, DEFAULT_INSTALL_TOKEN_TTL);
        putIfAbsent(FRPC_VERSION, DEFAULT_FRPC_VERSION);
        putIfAbsent(FRPC_DOWNLOAD_BASE, "");
    }

    public Map<String, String> getAll() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(SENSITIVE_PORTS, get(SENSITIVE_PORTS, DEFAULT_SENSITIVE_PORTS));
        result.put(RESERVED_SUBDOMAINS, get(RESERVED_SUBDOMAINS, DEFAULT_RESERVED_SUBDOMAINS));
        result.put(INSTALL_TOKEN_TTL_SECONDS, get(INSTALL_TOKEN_TTL_SECONDS, DEFAULT_INSTALL_TOKEN_TTL));
        result.put(FRPC_VERSION, get(FRPC_VERSION, DEFAULT_FRPC_VERSION));
        result.put(FRPC_DOWNLOAD_BASE, get(FRPC_DOWNLOAD_BASE, ""));
        return result;
    }

    public void update(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        values.forEach((key, value) -> {
            if (!ALLOWED_KEYS.contains(key)) {
                throw new BizException("不支持的配置项：" + key);
            }
            upsert(key, value == null ? "" : value.trim());
        });
    }

    public String get(String key, String defaultValue) {
        SysConfig config = configMapper.selectById(key);
        return config == null || config.getValue() == null ? defaultValue : config.getValue();
    }

    public int getInt(String key, int defaultValue) {
        String value = get(key, String.valueOf(defaultValue));
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public Set<Integer> getSensitivePorts() {
        return parseIntSet(get(SENSITIVE_PORTS, DEFAULT_SENSITIVE_PORTS));
    }

    public Set<String> getReservedSubdomains() {
        Set<String> result = new LinkedHashSet<>();
        for (String part : get(RESERVED_SUBDOMAINS, DEFAULT_RESERVED_SUBDOMAINS).split(",")) {
            String value = part.trim().toLowerCase();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    public void updateSensitivePorts(Set<Integer> ports) {
        if (ports == null) {
            throw new BizException("端口列表不能为空");
        }
        String value = ports.stream().sorted().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
        upsert(SENSITIVE_PORTS, value);
    }

    private Set<Integer> parseIntSet(String value) {
        Set<Integer> result = new LinkedHashSet<>();
        for (String part : value.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                result.add(Integer.parseInt(trimmed));
            } catch (NumberFormatException ignored) {
                // 忽略脏数据
            }
        }
        return result;
    }

    private void putIfAbsent(String key, String value) {
        if (configMapper.selectById(key) == null) {
            upsert(key, value);
        }
    }

    private void upsert(String key, String value) {
        SysConfig existing = configMapper.selectById(key);
        if (existing == null) {
            SysConfig config = new SysConfig();
            config.setKey(key);
            config.setValue(value);
            configMapper.insert(config);
        } else {
            existing.setValue(value);
            configMapper.updateById(existing);
        }
    }
}
