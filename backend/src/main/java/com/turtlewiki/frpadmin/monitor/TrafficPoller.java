package com.turtlewiki.frpadmin.monitor;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.node.FrpsAdminClient;
import com.turtlewiki.frpadmin.node.FrpsNode;
import com.turtlewiki.frpadmin.node.FrpsNodeMapper;
import com.turtlewiki.frpadmin.quota.QuotaService;
import com.turtlewiki.frpadmin.settings.SettingsService;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class TrafficPoller {

    private static final int SAMPLE_RETENTION_DAYS = 7;
    private static final int DAILY_RETENTION_DAYS = 365;

    private final FrpsNodeMapper nodeMapper;
    private final FrpsAdminClient adminClient;
    private final TunnelMapper tunnelMapper;
    private final TrafficSampleMapper sampleMapper;
    private final TrafficDailyMapper dailyMapper;
    private final AlertService alertService;
    private final SettingsService settingsService;
    private final QuotaService quotaService;

    private final Map<Long, TunnelState> states = new ConcurrentHashMap<>();

    @Scheduled(fixedDelayString = "${app.frp.traffic-interval-ms:300000}", initialDelayString = "15000")
    public void poll() {
        List<FrpsNode> nodes = nodeMapper.selectList(null);
        Set<Long> usersToCheck = new HashSet<>();
        for (FrpsNode node : nodes) {
            try {
                pollNode(node, usersToCheck);
            } catch (Exception e) {
                log.debug("traffic poll failed for node {}: {}", node.getName(), e.getMessage());
            }
        }
        for (Long userId : usersToCheck) {
            try {
                quotaService.checkUserQuota(userId);
            } catch (Exception e) {
                log.warn("quota check failed for user {}: {}", userId, e.getMessage());
            }
        }
    }

    private void pollNode(FrpsNode node, Set<Long> usersToCheck) {
        Map<String, ProxyTraffic> stats = new HashMap<>();
        for (String type : List.of("tcp", "http")) {
            try {
                JsonNode root = adminClient.proxies(node, type);
                JsonNode proxies = root.path("proxies");
                if (!proxies.isArray()) {
                    continue;
                }
                for (JsonNode proxy : proxies) {
                    String name = proxy.path("name").asText("");
                    if (name.isEmpty()) {
                        continue;
                    }
                    stats.put(name, new ProxyTraffic(
                            proxy.path("todayTrafficIn").asLong(0),
                            proxy.path("todayTrafficOut").asLong(0),
                            proxy.path("curConns").asInt(0)));
                }
            } catch (Exception e) {
                log.debug("fetch {} traffic failed for node {}: {}", type, node.getName(), e.getMessage());
            }
        }
        if (stats.isEmpty()) {
            return;
        }

        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        String todayText = today.toString();
        List<Tunnel> tunnels = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, node.getId()));

        for (Tunnel tunnel : tunnels) {
            ProxyTraffic current = stats.get(tunnel.getProxyName());
            if (current == null) {
                continue;
            }

            TunnelState state = states.get(tunnel.getId());
            if (state == null) {
                TrafficSample last = sampleMapper.lastByTunnel(tunnel.getId());
                state = last == null
                        ? new TunnelState(0, 0, todayText)
                        : new TunnelState(
                        last.getCumulativeIn() == null ? 0 : last.getCumulativeIn(),
                        last.getCumulativeOut() == null ? 0 : last.getCumulativeOut(),
                        dayOf(last.getSampledAt()));
                states.put(tunnel.getId(), state);
            }

            long deltaIn;
            long deltaOut;
            if (!todayText.equals(state.day())
                    || current.in() < state.in()
                    || current.out() < state.out()) {
                // 跨天或 frps 重启：当日累计值重置，增量取当前值
                deltaIn = current.in();
                deltaOut = current.out();
            } else {
                deltaIn = current.in() - state.in();
                deltaOut = current.out() - state.out();
            }

            if (deltaIn > 0 || deltaOut > 0) {
                TrafficSample sample = new TrafficSample();
                sample.setTunnelId(tunnel.getId());
                sample.setSampledAt(System.currentTimeMillis());
                sample.setInBytes(deltaIn);
                sample.setOutBytes(deltaOut);
                sample.setConnCount(current.conns());
                sample.setCumulativeIn(current.in());
                sample.setCumulativeOut(current.out());
                sampleMapper.insert(sample);
                dailyMapper.upsert(tunnel.getId(), todayText, deltaIn, deltaOut);
                checkTrafficAlert(tunnel, todayText);
                if (tunnel.getUserId() != null) {
                    usersToCheck.add(tunnel.getUserId());
                }
            }
            states.put(tunnel.getId(), new TunnelState(current.in(), current.out(), todayText));
        }
    }

    private void checkTrafficAlert(Tunnel tunnel, String todayText) {
        int thresholdMb = settingsService.getInt(SettingsService.ALERT_TRAFFIC_THRESHOLD_MB, 0);
        if (thresholdMb <= 0) {
            return;
        }
        Long total = dailyMapper.totalByTunnel(tunnel.getId(), todayText);
        long totalBytes = total == null ? 0 : total;
        long thresholdBytes = thresholdMb * 1024L * 1024L;
        if (totalBytes >= thresholdBytes) {
            alertService.raise("TRAFFIC_THRESHOLD", "WARNING", "TUNNEL", tunnel.getId(),
                    "流量超限: " + tunnel.getName(),
                    "今日流量 " + String.format("%.1f MB", totalBytes / 1048576.0)
                            + " 已超过阈值 " + thresholdMb + " MB。",
                    "traffic-" + tunnel.getId() + "-" + todayText);
        }
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void cleanup() {
        long sampleBefore = System.currentTimeMillis()
                - SAMPLE_RETENTION_DAYS * 24L * 3600 * 1000;
        sampleMapper.deleteBefore(sampleBefore);
        dailyMapper.deleteBefore(LocalDate.now().minusDays(DAILY_RETENTION_DAYS).toString());
        log.debug("traffic retention cleanup done");
    }

    private String dayOf(Long timestamp) {
        if (timestamp == null) {
            return LocalDate.now().toString();
        }
        return Instant.ofEpochMilli(timestamp)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toString();
    }

    private record TunnelState(long in, long out, String day) {
    }

    private record ProxyTraffic(long in, long out, int conns) {
    }
}
