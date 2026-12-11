package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class NodeStatusPoller {

    private final FrpsNodeMapper nodeMapper;
    private final FrpsAdminClient adminClient;
    private final TunnelMapper tunnelMapper;
    private final FrpClientMapper clientMapper;
    private final AlertService alertService;

    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    @Scheduled(fixedDelayString = "${app.frp.poll-interval-ms:30000}", initialDelayString = "5000")
    public void poll() {
        List<FrpsNode> nodes = nodeMapper.selectList(null);
        for (FrpsNode node : nodes) {
            try {
                FrpsAdminClient.ServerInfo info = adminClient.serverInfo(node);
                boolean wasOffline = "OFFLINE".equals(node.getStatus());
                failures.remove(node.getId());
                update(node.getId(), "ONLINE", info.version());
                if (wasOffline) {
                    alertService.resolve("NODE_OFFLINE", "NODE", node.getId());
                }
                updateProxies(node);
            } catch (Exception e) {
                int count = failures.merge(node.getId(), 1, Integer::sum);
                if (count >= 3) {
                    update(node.getId(), "OFFLINE", null);
                    markOffline(node.getId());
                    alertService.raise("NODE_OFFLINE", "CRITICAL", "NODE", node.getId(),
                            "节点离线: " + node.getName(),
                            "节点 " + node.getName() + " 连续 3 次健康检查失败，请检查 frps 服务与网络。",
                            "node-offline-" + node.getId());
                    log.warn("frps node {} is offline: {}", node.getName(), e.getMessage());
                } else {
                    log.debug("frps node {} check failed ({}/3): {}", node.getName(), count, e.getMessage());
                }
            }
        }
    }

    private void updateProxies(FrpsNode node) {
        Map<String, Boolean> proxyOnline = new HashMap<>();
        for (String type : List.of("tcp", "http")) {
            try {
                JsonNode root = adminClient.proxies(node, type);
                JsonNode proxies = root.path("proxies");
                if (proxies.isArray()) {
                    for (JsonNode proxy : proxies) {
                        String name = proxy.path("name").asText("");
                        if (!name.isEmpty()) {
                            proxyOnline.put(name, "online".equalsIgnoreCase(proxy.path("status").asText("")));
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("fetch {} proxies failed for node {}: {}", type, node.getName(), e.getMessage());
            }
        }

        List<Tunnel> tunnels = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, node.getId()));
        if (tunnels.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        Map<Long, Boolean> clientOnline = new HashMap<>();
        for (Tunnel tunnel : tunnels) {
            boolean online = proxyOnline.getOrDefault(tunnel.getProxyName(), false);
            String runtime = online ? "ONLINE" : "OFFLINE";
            boolean changed = !runtime.equals(tunnel.getRuntimeStatus());
            if (changed || (online && tunnel.getLastOnlineAt() == null)) {
                tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                        .eq(Tunnel::getId, tunnel.getId())
                        .set(Tunnel::getRuntimeStatus, runtime)
                        .set(online, Tunnel::getLastOnlineAt, now)
                        .set(Tunnel::getUpdatedAt, now));
            }
            if (changed) {
                if (online) {
                    alertService.resolve("TUNNEL_OFFLINE", "TUNNEL", tunnel.getId());
                } else if ("ENABLED".equals(tunnel.getStatus())
                        && tunnel.getLastOnlineAt() != null) {
                    alertService.raise("TUNNEL_OFFLINE", "WARNING", "TUNNEL", tunnel.getId(),
                            "隧道离线: " + tunnel.getName(),
                            "隧道 " + tunnel.getName() + " 在节点 " + node.getName() + " 上不在线。",
                            "tunnel-offline-" + tunnel.getId());
                }
            }
            if (tunnel.getClientId() != null) {
                clientOnline.merge(tunnel.getClientId(), online, (left, right) -> left || right);
            }
        }

        clientOnline.forEach((clientId, online) ->
                clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                        .eq(FrpClient::getId, clientId)
                        .set(FrpClient::getStatus, online ? "ONLINE" : "OFFLINE")
                        .set(online, FrpClient::getLastSeenAt, now)
                        .set(FrpClient::getUpdatedAt, now)));
    }

    private void markOffline(Long nodeId) {
        long now = System.currentTimeMillis();
        tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, nodeId)
                .set(Tunnel::getRuntimeStatus, "UNKNOWN")
                .set(Tunnel::getUpdatedAt, now));
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getNodeId, nodeId)
                .set(FrpClient::getStatus, "OFFLINE")
                .set(FrpClient::getUpdatedAt, now));
    }

    private void update(Long id, String status, String version) {
        nodeMapper.update(null, new LambdaUpdateWrapper<FrpsNode>()
                .eq(FrpsNode::getId, id)
                .set(FrpsNode::getStatus, status)
                .set(FrpsNode::getVersion, version)
                .set(FrpsNode::getLastCheckedAt, System.currentTimeMillis())
                .set(FrpsNode::getUpdatedAt, System.currentTimeMillis()));
    }
}
