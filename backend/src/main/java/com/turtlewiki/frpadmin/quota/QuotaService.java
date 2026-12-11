package com.turtlewiki.frpadmin.quota;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.monitor.TrafficDailyMapper;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import com.turtlewiki.frpadmin.user.SysUser;
import com.turtlewiki.frpadmin.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class QuotaService {

    private final SysUserMapper userMapper;
    private final TunnelMapper tunnelMapper;
    private final TrafficDailyMapper dailyMapper;
    private final AlertService alertService;
    private final AuditService auditService;

    /**
     * 按用户月度流量配额检查：超限停用其启用中的隧道；恢复后自动重新启用。
     * 注意：手动模式下停用只影响后续生成的配置，客户端重新拉取后才会真正断开。
     */
    public void checkUserQuota(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            return;
        }
        int quotaMb = user.getMonthlyTrafficMb() == null ? 0 : user.getMonthlyTrafficMb();
        String monthStart = LocalDate.now().withDayOfMonth(1).toString();
        long usage = dailyMapper.monthUsageByUser(userId, monthStart);
        if (quotaMb > 0 && usage >= quotaMb * 1024L * 1024L) {
            disableTunnels(user, usage, quotaMb);
        } else {
            recoverTunnels(userId);
        }
    }

    private void disableTunnels(SysUser user, long usage, int quotaMb) {
        List<Tunnel> enabled = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getUserId, user.getId())
                .eq(Tunnel::getStatus, "ENABLED"));
        long now = System.currentTimeMillis();
        String reason = "本月流量已超配额（" + formatMb(usage) + " / " + quotaMb
                + " MB）。调整配额或下月自动恢复，客户端重新拉取配置后生效。";
        for (Tunnel tunnel : enabled) {
            tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                    .eq(Tunnel::getId, tunnel.getId())
                    .set(Tunnel::getStatus, "DISABLED")
                    .set(Tunnel::getAutoDisabled, 1)
                    .set(Tunnel::getDisabledReason, reason)
                    .set(Tunnel::getAutoDisabledAt, now)
                    .set(Tunnel::getUpdatedAt, now));
        }

        long autoDisabled = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getUserId, user.getId())
                .eq(Tunnel::getAutoDisabled, 1));
        alertService.raise("QUOTA_EXCEEDED", "WARNING", "USER", user.getId(),
                "流量配额超限: " + user.getUsername(),
                "本月已用 " + formatMb(usage) + " MB，配额 " + quotaMb + " MB，已自动停用 "
                        + autoDisabled + " 条隧道（客户端重新拉取配置后生效）。",
                "quota-" + user.getId() + "-" + YearMonth.now());

        if (!enabled.isEmpty()) {
            auditService.log("QUOTA_DISABLE", "USER", user.getId(), Map.of(
                    "usageMb", formatMb(usage),
                    "quotaMb", quotaMb,
                    "disabledTunnels", enabled.size()));
            log.info("quota exceeded, user={}, usage={} MB, quota={} MB, disabled={}",
                    user.getUsername(), formatMb(usage), quotaMb, enabled.size());
        }
    }

    private void recoverTunnels(Long userId) {
        List<Tunnel> autoDisabled = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getUserId, userId)
                .eq(Tunnel::getAutoDisabled, 1));
        if (autoDisabled.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Tunnel tunnel : autoDisabled) {
            tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                    .eq(Tunnel::getId, tunnel.getId())
                    .set(Tunnel::getStatus, "ENABLED")
                    .set(Tunnel::getAutoDisabled, 0)
                    .set(Tunnel::getDisabledReason, null)
                    .set(Tunnel::getAutoDisabledAt, null)
                    .set(Tunnel::getUpdatedAt, now));
        }
        alertService.resolve("QUOTA_EXCEEDED", "USER", userId);
        auditService.log("QUOTA_RECOVER", "USER", userId,
                Map.of("enabledTunnels", autoDisabled.size()));
        log.info("quota recovered, user={}, enabled={}", userId, autoDisabled.size());
    }

    /**
     * 每天检查一次：月初自动恢复，也处理管理员调整配额后没有新流量的场景。
     */
    @Scheduled(cron = "0 10 0 * * *")
    public void checkAllUsers() {
        for (SysUser user : userMapper.selectList(null)) {
            try {
                checkUserQuota(user.getId());
            } catch (Exception e) {
                log.warn("quota check failed for user {}: {}", user.getUsername(), e.getMessage());
            }
        }
    }

    private String formatMb(long bytes) {
        return String.format("%.1f", bytes / 1048576.0);
    }
}
