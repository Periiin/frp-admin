package com.turtlewiki.frpadmin.backup;

import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.sqlite.SQLiteConnection;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class BackupService {

    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final Pattern FILE_PATTERN = Pattern.compile("^frp-admin-\\d{8}-\\d{6}-\\d{3}\\.db$");
    private static final long SYSTEM_TARGET_ID = 0L;

    private final DataSource dataSource;
    private final AppProperties properties;
    private final AlertService alertService;
    private final AuditService auditService;

    private final ReentrantLock lock = new ReentrantLock();

    public Path databasePath() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA database_list")) {
            while (resultSet.next()) {
                if ("main".equals(resultSet.getString("name"))) {
                    String file = resultSet.getString("file");
                    if (StringUtils.hasText(file)) {
                        return Path.of(file).toAbsolutePath().normalize();
                    }
                }
            }
        } catch (SQLException e) {
            throw new BizException(500, "无法定位 SQLite 数据库文件：" + e.getMessage());
        }
        throw new BizException(500, "无法定位 SQLite 数据库文件（可能是内存数据库）");
    }

    public Path backupDir() {
        String configured = properties.getBackup().getDir();
        Path dir;
        if (StringUtils.hasText(configured)) {
            dir = Path.of(configured.trim()).toAbsolutePath().normalize();
        } else {
            Path me = databasePath();
            Path parent = me.getParent();
            dir = (parent == null ? Path.of(".").toAbsolutePath() : parent).resolve("backup").normalize();
        }
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BizException(500, "无法创建备份目录 " + dir + "：" + e.getMessage());
        }
        return dir;
    }

    public BackupFile create(String trigger) {
        if (!lock.tryLock()) {
            throw new BizException(409, "备份或恢复正在进行中，请稍后再试");
        }
        Path temp = null;
        Path target = null;
        boolean moved = false;
        try {
            Path dir = backupDir();
            Path dbPath = databasePath();
            if (!Files.isRegularFile(dbPath)) {
                throw new BizException(500, "数据库文件不存在：" + dbPath);
            }
            String name = "frp-admin-" + LocalDateTime.now().format(FILE_TIME) + ".db";
            target = dir.resolve(name);
            temp = dir.resolve(".tmp-" + UUID.randomUUID() + ".db");
            Files.deleteIfExists(temp);

            doBackup(temp);
            verifyBackupFile(temp);
            try {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // 非 POSIX 文件系统
            }
            move(temp, target);
            moved = true;
            cleanupOld(dir);
            alertService.resolve("BACKUP_FAILED", "SYSTEM", SYSTEM_TARGET_ID);
            alertService.resolve("BACKUP_STALE", "SYSTEM", SYSTEM_TARGET_ID);
            long size = Files.size(target);
            long createdAt = Files.getLastModifiedTime(target).toMillis();
            auditService.log(null, "system", "BACKUP_CREATE", "SYSTEM", SYSTEM_TARGET_ID,
                    Map.of("name", name, "trigger", trigger == null ? "" : trigger));
            log.info("database backup created: {} ({} bytes)", name, size);
            return new BackupFile(name, size, createdAt);
        } catch (Exception e) {
            if (!moved && target != null) {
                deleteQuietly(target);
            }
            String message = truncate(e.getMessage(), 500);
            alertService.raise("BACKUP_FAILED", "CRITICAL", "SYSTEM", SYSTEM_TARGET_ID,
                    "数据库备份失败", message == null ? "备份失败" : message, "backup-failed");
            auditService.log(null, "system", "BACKUP_CREATE_FAILED", "SYSTEM", SYSTEM_TARGET_ID,
                    Map.of("error", message == null ? "unknown" : message));
            log.warn("database backup failed: {}", message);
            if (e instanceof BizException biz) {
                throw biz;
            }
            throw new BizException(500, "备份失败：" + message);
        } finally {
            if (temp != null) {
                deleteQuietly(temp);
            }
            lock.unlock();
        }
    }

    public List<BackupFile> list() {
        Path dir = backupDir();
        try (Stream<Path> stream = Files.list(dir)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> FILE_PATTERN.matcher(path.getFileName().toString()).matches())
                    .map(this::toFileInfo)
                    .sorted(Comparator.comparingLong(BackupFile::createdAt).reversed())
                    .toList();
        } catch (IOException e) {
            throw new BizException(500, "读取备份目录失败：" + e.getMessage());
        }
    }

    public Long latestBackupAt() {
        List<BackupFile> files = list();
        return files.isEmpty() ? null : files.get(0).createdAt();
    }

    public Path resolveFile(String name) {
        if (!StringUtils.hasText(name) || !FILE_PATTERN.matcher(name).matches()) {
            throw new BizException(400, "备份文件名不合法");
        }
        Path dir = backupDir();
        Path file = dir.resolve(name).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            throw new BizException(404, "备份文件不存在");
        }
        return file;
    }

    public BackupFile restore(String name) {
        if (!lock.tryLock()) {
            throw new BizException(409, "备份或恢复正在进行中，请稍后再试");
        }
        try {
            Path source = resolveFile(name);
            verifyBackupFile(source);
            try (Connection connection = dataSource.getConnection()) {
                SQLiteConnection sqlite = connection.unwrap(SQLiteConnection.class);
                int rc = sqlite.getDatabase().restore("main", source.toString(), null);
                if (rc != 0) {
                    throw new BizException(500, "SQLite restore 返回错误码 " + rc);
                }
            } catch (SQLException e) {
                throw new BizException(500, "SQLite restore 失败：" + e.getMessage());
            }
            verifyLiveIntegrity();
            log.warn("database restored from backup: {}", name);
            return toFileInfo(source);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(500, "恢复失败：" + e.getMessage());
        } finally {
            lock.unlock();
        }
    }

    public void delete(String name) {
        if (!lock.tryLock()) {
            throw new BizException(409, "备份或恢复正在进行中，请稍后再试");
        }
        try {
            Path file = resolveFile(name);
            try {
                Files.delete(file);
            } catch (IOException e) {
                throw new BizException(500, "删除备份失败：" + e.getMessage());
            }
        } finally {
            lock.unlock();
        }
    }

    @Scheduled(cron = "${app.backup.cron:0 0 3 * * *}")
    public void scheduledBackup() {
        if (!properties.getBackup().isEnabled()) {
            return;
        }
        try {
            create("SCHEDULED");
        } catch (Exception e) {
            log.warn("scheduled database backup failed: {}", e.getMessage());
        }
    }

    private void doBackup(Path destination) {
        try (Connection connection = dataSource.getConnection()) {
            SQLiteConnection sqlite = connection.unwrap(SQLiteConnection.class);
            int rc = sqlite.getDatabase().backup("main", destination.toString(), null);
            if (rc != 0) {
                throw new BizException(500, "SQLite backup 返回错误码 " + rc);
            }
        } catch (SQLException e) {
            throw new BizException(500, "SQLite backup 失败：" + e.getMessage());
        }
    }

    private void verifyBackupFile(Path file) {
        String url = "jdbc:sqlite:" + file.toAbsolutePath();
        try (Connection connection = DriverManager.getConnection(url);
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA integrity_check")) {
            if (!resultSet.next() || !"ok".equalsIgnoreCase(resultSet.getString(1))) {
                throw new BizException(500, "备份完整性校验未通过");
            }
        } catch (SQLException e) {
            throw new BizException(500, "备份完整性校验失败：" + e.getMessage());
        }
    }

    private void verifyLiveIntegrity() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA integrity_check")) {
            if (!resultSet.next() || !"ok".equalsIgnoreCase(resultSet.getString(1))) {
                throw new BizException(500, "恢复后数据库完整性校验未通过");
            }
        } catch (SQLException e) {
            throw new BizException(500, "恢复后数据库完整性校验失败：" + e.getMessage());
        }
    }

    private void cleanupOld(Path dir) {
        int retentionDays = properties.getBackup().getRetentionDays();
        if (retentionDays <= 0) {
            return;
        }
        long cutoff = System.currentTimeMillis() - retentionDays * 24L * 3600 * 1000;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> FILE_PATTERN.matcher(path.getFileName().toString()).matches())
                    .forEach(path -> {
                        try {
                            if (Files.getLastModifiedTime(path).toMillis() < cutoff) {
                                Files.deleteIfExists(path);
                            }
                        } catch (IOException e) {
                            log.warn("cleanup old backup failed: {} ({})", path.getFileName(), e.getMessage());
                        }
                    });
        } catch (IOException e) {
            log.warn("cleanup old backups failed: {}", e.getMessage());
        }
    }

    private BackupFile toFileInfo(Path path) {
        try {
            return new BackupFile(path.getFileName().toString(),
                    Files.size(path), Files.getLastModifiedTime(path).toMillis());
        } catch (IOException e) {
            return new BackupFile(path.getFileName().toString(), 0L, 0L);
        }
    }

    private void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // ignore
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    public record BackupFile(String name, long size, long createdAt) {
    }
}
