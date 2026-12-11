package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class NodeStatusPoller {

    private final FrpsNodeMapper nodeMapper;
    private final FrpsAdminClient adminClient;

    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    @Scheduled(fixedDelayString = "${app.frp.poll-interval-ms:30000}", initialDelayString = "5000")
    public void poll() {
        List<FrpsNode> nodes = nodeMapper.selectList(null);
        for (FrpsNode node : nodes) {
            try {
                FrpsAdminClient.ServerInfo info = adminClient.serverInfo(node);
                failures.remove(node.getId());
                update(node.getId(), "ONLINE", info.version());
            } catch (Exception e) {
                int count = failures.merge(node.getId(), 1, Integer::sum);
                if (count >= 3) {
                    update(node.getId(), "OFFLINE", null);
                    log.warn("frps node {} is offline: {}", node.getName(), e.getMessage());
                } else {
                    log.debug("frps node {} check failed ({}/3): {}", node.getName(), count, e.getMessage());
                }
            }
        }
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
