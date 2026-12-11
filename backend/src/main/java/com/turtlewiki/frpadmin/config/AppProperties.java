package com.turtlewiki.frpadmin.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** AES-GCM 主密钥，Base64 编码的 32 字节。 */
    private String secretKey;

    /** 首次启动创建 admin 时使用的密码。 */
    private String adminInitPassword = "admin123";

    /** 安装命令使用的外部访问地址，如 https://admin.turtlewiki.com；为空则从请求推导。 */
    private String publicBaseUrl;

    /** 平台缓存的 frpc 二进制目录。 */
    private String frpcBinDir = "./data/bin";

    private Frp frp = new Frp();

    @Data
    public static class Frp {
        /** 是否允许平台执行配置校验、写入和重启 frps。 */
        private boolean applyEnabled = false;
        private String frpsBin = "/usr/local/bin/frps";
        private String configPath = "/etc/frp/frps.toml";
        private String backupDir = "/var/lib/frp-admin/backup";
        private String restartCommand = "sudo systemctl restart frps";
        private long healthTimeoutMs = 15_000;
        private long verifyTimeoutMs = 5_000;
        private long pollIntervalMs = 30_000;
        private long trafficIntervalMs = 300_000;
    }
}
