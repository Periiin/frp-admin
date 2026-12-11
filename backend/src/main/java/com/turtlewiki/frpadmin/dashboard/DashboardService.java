package com.turtlewiki.frpadmin.dashboard;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.monitor.TrafficDailyMapper;
import com.turtlewiki.frpadmin.node.FrpsNode;
import com.turtlewiki.frpadmin.node.FrpsNodeMapper;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import com.turtlewiki.frpadmin.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final SysUserMapper userMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpsNodeMapper nodeMapper;
    private final TrafficDailyMapper trafficDailyMapper;
    private final AuditService auditService;
    private final AlertService alertService;

    public Overview overview() {
        long users = userMapper.selectCount(null);
        long tunnels = tunnelMapper.selectCount(null);
        long onlineTunnels = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getRuntimeStatus, "ONLINE"));
        long nodes = nodeMapper.selectCount(null);
        long onlineNodes = nodeMapper.selectCount(new LambdaQueryWrapper<FrpsNode>()
                .eq(FrpsNode::getStatus, "ONLINE"));

        Map<String, Object> traffic = trafficDailyMapper.sumByDay(LocalDate.now().toString());
        long todayIn = number(firstNonNull(traffic, "inBytes", "in_bytes"));
        long todayOut = number(firstNonNull(traffic, "outBytes", "out_bytes"));

        List<NodeSummary> nodeSummaries = nodeMapper.selectList(new LambdaQueryWrapper<FrpsNode>()
                        .orderByAsc(FrpsNode::getId))
                .stream()
                .map(node -> new NodeSummary(node.getId(), node.getName(), node.getStatus(),
                        node.getVersion(), node.getLastCheckedAt()))
                .toList();

        List<AuditItem> recentAudits = auditService.recent(8).stream()
                .map(item -> new AuditItem(item.getId(), item.getUsername(), item.getAction(),
                        item.getTargetType(), item.getTargetId(), item.getIp(), item.getCreatedAt()))
                .toList();

        return new Overview(users, tunnels, onlineTunnels, nodes, onlineNodes,
                alertService.countOpen(), todayIn, todayOut, nodeSummaries, recentAudits);
    }

    public List<TrafficPoint> traffic(int days) {
        int safeDays = Math.min(Math.max(days, 1), 30);
        LocalDate today = LocalDate.now();
        String from = today.minusDays(safeDays - 1L).toString();
        Map<String, Map<String, Object>> byDay = trafficDailyMapper.dailySince(from).stream()
                .collect(Collectors.toMap(
                        row -> String.valueOf(row.get("day")),
                        row -> row,
                        (left, right) -> left));

        List<TrafficPoint> points = new ArrayList<>(safeDays);
        for (int i = safeDays - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            Map<String, Object> row = byDay.get(date.toString());
            points.add(new TrafficPoint(
                    date.toString(),
                    row == null ? 0 : number(firstNonNull(row, "inBytes", "in_bytes")),
                    row == null ? 0 : number(firstNonNull(row, "outBytes", "out_bytes"))));
        }
        return points;
    }

    private Object firstNonNull(Map<String, Object> map, String... keys) {
        if (map == null) {
            return null;
        }
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    public record Overview(
            long users,
            long tunnels,
            long onlineTunnels,
            long nodes,
            long onlineNodes,
            long openAlerts,
            long todayInBytes,
            long todayOutBytes,
            List<NodeSummary> nodeList,
            List<AuditItem> recentAudits) {
    }

    public record NodeSummary(
            Long id,
            String name,
            String status,
            String version,
            Long lastCheckedAt) {
    }

    public record AuditItem(
            Long id,
            String username,
            String action,
            String targetType,
            Long targetId,
            String ip,
            Long createdAt) {
    }

    public record TrafficPoint(String day, long inBytes, long outBytes) {
    }
}
