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
    private Domain domain = new Domain();
    private Backup backup = new Backup();
    private Monitor monitor = new Monitor();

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

    @Data
    public static class Domain {
        /** 是否启用自定义域名证书签发（需要 root 辅助脚本与 acme.sh）。 */
        private boolean certEnabled = false;
        /** 证书辅助脚本命令，平台用户经 sudo 调用。 */
        private String certHelper = "sudo /usr/local/bin/frp-cert-helper";
        /** DNS TXT 校验使用的 DoH JSON 接口。 */
        private String dnsResolverUrl = "https://dns.alidns.com/resolve";
        /** 证书辅助脚本最长执行时间（毫秒）。 */
        private long certHelperTimeoutMs = 180_000;
    }

    @Data
    public static class Backup {
        /** 是否启用每日自动备份。 */
        private boolean enabled = true;
        /** 备份目录；留空时使用数据库文件同级的 backup 子目录。 */
        private String dir = "";
        /** 备份文件保留天数，0 表示不自动清理。 */
        private int retentionDays = 14;
    }

    @Data
    public static class Monitor {
        /** 启用 Agent 的客户端超过多少秒未上报视为离线。 */
        private int agentOfflineSeconds = 180;
        /** 磁盘使用率达到该百分比触发告警。 */
        private int diskWarnPercent = 85;
        /** 磁盘使用率低于该百分比时自动关闭告警。 */
        private int diskResolvePercent = 80;
    }
}
