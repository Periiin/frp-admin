package com.turtlewiki.frpadmin.backup;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import com.turtlewiki.frpadmin.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/backups")
@SaCheckRole("ADMIN")
@RequiredArgsConstructor
public class BackupController {

    private final BackupService backupService;
    private final AuditService auditService;

    @GetMapping
    public ApiResult<List<BackupService.BackupFile>> list() {
        return ApiResult.ok(backupService.list());
    }

    @PostMapping
    public ApiResult<BackupService.BackupFile> create() {
        return ApiResult.ok(backupService.create("MANUAL"));
    }

    @GetMapping("/{name}/download")
    public ResponseEntity<Resource> download(@PathVariable String name) {
        Path path = backupService.resolveFile(name);
        auditService.log("BACKUP_DOWNLOAD", "SYSTEM", 0L, Map.of("name", name));
        try {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(Files.size(path))
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + name + "\"")
                    .body(new FileSystemResource(path));
        } catch (Exception e) {
            throw new BizException(500, "读取备份文件失败：" + e.getMessage());
        }
    }

    @PostMapping("/{name}/restore")
    public ApiResult<BackupService.BackupFile> restore(@PathVariable String name,
                                                       @RequestBody RestoreRequest request) {
        if (request == null || !"RESTORE".equals(request.confirm())) {
            throw new BizException(400, "请输入 RESTORE 确认恢复");
        }
        BackupService.BackupFile restored = backupService.restore(name);
        auditService.log("BACKUP_RESTORE", "SYSTEM", 0L, Map.of("name", name));
        return ApiResult.ok(restored);
    }

    @DeleteMapping("/{name}")
    public ApiResult<Void> delete(@PathVariable String name) {
        backupService.delete(name);
        auditService.log("BACKUP_DELETE", "SYSTEM", 0L, Map.of("name", name));
        return ApiResult.ok();
    }

    public record RestoreRequest(String confirm) {
    }
}
