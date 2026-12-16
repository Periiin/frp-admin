package com.turtlewiki.frpadmin.ops;

import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.backup.BackupService;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class SystemMonitorService {

    private static final long SYSTEM_TARGET_ID = 0L;
    private static final long BACKUP_STALE_MS = 36L * 3600 * 1000;

    private final AppProperties properties;
    private final FrpClientMapper clientMapper;
    private final BackupService backupService;
    private final AlertService alertService;

    private final long startedAt = System.currentTimeMillis();
    private volatile OpsDtos.DiskStatus cachedDisk;
    private volatile long cachedDiskAt;

    public OpsDtos.DiskStatus diskStatus() {
        long now = System.currentTimeMillis();
        OpsDtos.DiskStatus disk = cachedDisk;
        if (disk != null && now - cachedDiskAt < 60_000L) {
            return disk;
        }
        disk = computeDiskStatus();
        cachedDisk = disk;
        cachedDiskAt = now;
        return disk;
    }

    private OpsDtos.DiskStatus computeDiskStatus() {
        long now = System.currentTimeMillis();
        try {
            Path dbPath = backupService.databasePath();
            Path existing = Files.exists(dbPath) ? dbPath : dbPath.getParent();
            FileStore store = Files.getFileStore(existing);
            long total = store.getTotalSpace();
            long usable = store.getUsableSpace();
            long used = Math.max(0, total - usable);
            double percent = total <= 0 ? 0 : Math.round(used * 10000.0 / total) / 100.0;
            return new OpsDtos.DiskStatus(existing.toString(), total, usable, used, percent, now);
        } catch (Exception e) {
            log.debug("compute disk status failed: {}", e.getMessage());
            return new OpsDtos.DiskStatus("", 0, 0, 0, 0.0, now);
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void checkAgents() {
        long now = System.currentTimeMillis();
        long offlineMs = Math.max(60, properties.getMonitor().getAgentOfflineSeconds()) * 1000L;
        List<FrpClient> clients = clientMapper.selectList(null);
        for (FrpClient client : clients) {
            if (!StringUtils.hasText(client.getAgentKeyHash())) {
                alertService.resolve("AGENT_OFFLINE", "CLIENT", client.getId());
                continue;
            }
            long reference = client.getLastSeenAt() != null
                    ? client.getLastSeenAt()
                    : (client.getUpdatedAt() != null ? client.getUpdatedAt() : now);
            if (now - reference > offlineMs) {
                alertService.raise("AGENT_OFFLINE", "WARNING", "CLIENT", client.getId(),
                        "Agent 离线: " + client.getName(),
                        "Agent 超过 " + (offlineMs / 1000) + " 秒未上报，请检查客户端 frp-agent 服务。",
                        "agent-offline-" + client.getId());
            } else {
                alertService.resolve("AGENT_OFFLINE", "CLIENT", client.getId());
            }
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 45_000)
    public void checkDisk() {
        OpsDtos.DiskStatus disk = diskStatus();
        if (disk.totalBytes() <= 0) {
            return;
        }
        int warn = clamp(properties.getMonitor().getDiskWarnPercent(), 1, 100);
        int resolveAt = clamp(properties.getMonitor().getDiskResolvePercent(), 1, warn);
        if (disk.usedPercent() >= warn) {
            alertService.raise("DISK_USAGE", "WARNING", "SYSTEM", SYSTEM_TARGET_ID,
                    "磁盘空间不足",
                    String.format(Locale.ROOT, "数据盘已使用 %.1f%%，剩余 %d MB。",
                            disk.usedPercent(), disk.usableBytes() / 1024 / 1024),
                    "disk-usage");
        } else if (disk.usedPercent() < resolveAt) {
            alertService.resolve("DISK_USAGE", "SYSTEM", SYSTEM_TARGET_ID);
        }
    }

    @Scheduled(cron = "0 15 * * * *")
    public void checkBackupFreshness() {
        if (!properties.getBackup().isEnabled()) {
            alertService.resolve("BACKUP_STALE", "SYSTEM", SYSTEM_TARGET_ID);
            return;
        }
        long now = System.currentTimeMillis();
        Long latest;
        try {
            latest = backupService.latestBackupAt();
        } catch (Exception e) {
            log.debug("read latest backup failed: {}", e.getMessage());
            return;
        }
        if (latest != null) {
            if (now - latest > BACKUP_STALE_MS) {
                alertService.raise("BACKUP_STALE", "WARNING", "SYSTEM", SYSTEM_TARGET_ID,
                        "数据库备份过期",
                        "最近一次备份已超过 36 小时，请检查定时备份是否成功。",
                        "backup-stale");
            } else {
                alertService.resolve("BACKUP_STALE", "SYSTEM", SYSTEM_TARGET_ID);
            }
        } else if (now - startedAt > BACKUP_STALE_MS) {
            alertService.raise("BACKUP_STALE", "WARNING", "SYSTEM", SYSTEM_TARGET_ID,
                    "尚无数据库备份",
                    "超过 36 小时未生成备份，请手动执行一次备份或检查备份配置。",
                    "backup-stale");
        }
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
