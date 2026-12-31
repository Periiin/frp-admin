package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.turtlewiki.frpadmin.common.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 本机节点端口与端口池冲突检测。
 * 目前只对 adminAddr 为本机回环地址的节点启用检测（远程节点由各自主机负责）。
 */
@Service
@RequiredArgsConstructor
public class NodePortConflictService {

    private final HostPortScanner hostPortScanner;
    private final FrpsNodeMapper nodeMapper;
    private final PortPoolMapper portPoolMapper;

    public void validateNodePorts(Long nodeId, String adminAddr, Integer bindPort,
                                  Integer adminPort, Integer vhostHttpPort) {
        List<String> conflicts = checkNodePorts(nodeId, adminAddr, bindPort, adminPort, vhostHttpPort);
        if (!conflicts.isEmpty()) {
            throw new BizException(409, "端口冲突：" + String.join("；", conflicts));
        }
    }

    public List<String> checkNodePorts(Long nodeId, String adminAddr, Integer bindPort,
                                       Integer adminPort, Integer vhostHttpPort) {
        if (!isLocalAdmin(adminAddr)) {
            return List.of();
        }
        FrpsNode current = nodeId == null ? null : nodeMapper.selectById(nodeId);
        Set<Integer> ownPorts = new HashSet<>();
        if (current != null) {
            addPort(ownPorts, current.getBindPort());
            addPort(ownPorts, current.getAdminPort());
            addPort(ownPorts, current.getVhostHttpPort());
        }

        Map<Integer, HostPortScanner.HostPort> listening = hostPortScanner.scanMap();
        List<FrpsNode> otherLocalNodes = nodeMapper.selectList(null).stream()
                .filter(node -> !Objects.equals(node.getId(), nodeId))
                .filter(node -> isLocalAdmin(node.getAdminAddr()))
                .toList();
        List<PoolOwner> otherPools = loadPools(otherLocalNodes);

        LinkedHashSet<String> conflicts = new LinkedHashSet<>();
        checkFields(bindPort, adminPort, vhostHttpPort, conflicts);
        checkField("bindPort", bindPort, ownPorts, listening, otherLocalNodes, otherPools, conflicts);
        checkField("adminPort", adminPort, ownPorts, listening, otherLocalNodes, otherPools, conflicts);
        checkField("vhostHTTPPort", vhostHttpPort, ownPorts, listening, otherLocalNodes, otherPools, conflicts);
        return new ArrayList<>(conflicts);
    }

    public void validatePoolRange(Long nodeId, int start, int end) {
        List<String> conflicts = checkPoolRange(nodeId, start, end);
        if (!conflicts.isEmpty()) {
            throw new BizException(409, "端口池冲突：" + String.join("；", conflicts));
        }
    }

    public List<String> checkPoolRange(Long nodeId, int start, int end) {
        FrpsNode current = nodeId == null ? null : nodeMapper.selectById(nodeId);
        if (current == null || !isLocalAdmin(current.getAdminAddr())) {
            return List.of();
        }
        List<FrpsNode> otherLocalNodes = nodeMapper.selectList(null).stream()
                .filter(node -> !Objects.equals(node.getId(), nodeId))
                .filter(node -> isLocalAdmin(node.getAdminAddr()))
                .toList();
        List<PoolOwner> otherPools = loadPools(otherLocalNodes);

        LinkedHashSet<String> conflicts = new LinkedHashSet<>();
        for (FrpsNode node : otherLocalNodes) {
            if (node.getBindPort() != null && node.getBindPort() >= start && node.getBindPort() <= end) {
                conflicts.add("区间包含节点「" + node.getName() + "」的 bindPort " + node.getBindPort());
            }
            if (node.getAdminPort() != null && node.getAdminPort() >= start && node.getAdminPort() <= end) {
                conflicts.add("区间包含节点「" + node.getName() + "」的 adminPort " + node.getAdminPort());
            }
            if (node.getVhostHttpPort() != null
                    && node.getVhostHttpPort() >= start && node.getVhostHttpPort() <= end) {
                conflicts.add("区间包含节点「" + node.getName() + "」的 vhostHTTPPort " + node.getVhostHttpPort());
            }
        }
        for (PoolOwner owner : otherPools) {
            int otherStart = owner.pool().getStartPort();
            int otherEnd = owner.pool().getEndPort();
            if (start <= otherEnd && end >= otherStart) {
                conflicts.add("与节点「" + owner.nodeName() + "」的端口池 "
                        + otherStart + "-" + otherEnd + " 重叠");
            }
        }
        return new ArrayList<>(conflicts);
    }

    private void checkFields(Integer bindPort, Integer adminPort, Integer vhostHttpPort,
                             Set<String> conflicts) {
        Map<Integer, String> seen = new LinkedHashMap<>();
        putField(seen, bindPort, "bindPort", conflicts);
        putField(seen, adminPort, "adminPort", conflicts);
        putField(seen, vhostHttpPort, "vhostHTTPPort", conflicts);
    }

    private void putField(Map<Integer, String> seen, Integer port, String label,
                          Set<String> conflicts) {
        if (port == null) {
            return;
        }
        String previous = seen.putIfAbsent(port, label);
        if (previous != null) {
            conflicts.add("端口 " + port + " 同时用于 " + previous + " 和 " + label);
        }
    }

    private void checkField(String label, Integer port, Set<Integer> ownPorts,
                            Map<Integer, HostPortScanner.HostPort> listening,
                            List<FrpsNode> otherNodes, List<PoolOwner> otherPools,
                            Set<String> conflicts) {
        if (port == null || ownPorts.contains(port)) {
            return;
        }
        HostPortScanner.HostPort hostPort = listening.get(port);
        if (hostPort != null) {
            String process = StringUtils.hasText(hostPort.process()) ? hostPort.process() : null;
            String pid = hostPort.pid() == null ? "" : "，PID " + hostPort.pid();
            conflicts.add(label + " " + port + " 已被本机进程占用"
                    + (process == null ? "" : "（" + process + pid + "）"));
        }
        for (FrpsNode node : otherNodes) {
            if (port.equals(node.getBindPort())) {
                conflicts.add("端口 " + port + " 与节点「" + node.getName() + "」的 bindPort 冲突");
            }
            if (port.equals(node.getAdminPort())) {
                conflicts.add("端口 " + port + " 与节点「" + node.getName() + "」的 adminPort 冲突");
            }
            if (port.equals(node.getVhostHttpPort())) {
                conflicts.add("端口 " + port + " 与节点「" + node.getName() + "」的 vhostHTTPPort 冲突");
            }
        }
        for (PoolOwner owner : otherPools) {
            if (port >= owner.pool().getStartPort() && port <= owner.pool().getEndPort()) {
                conflicts.add("端口 " + port + " 位于节点「" + owner.nodeName() + "」的端口池 "
                        + owner.pool().getStartPort() + "-" + owner.pool().getEndPort() + " 内");
            }
        }
    }

    private List<PoolOwner> loadPools(List<FrpsNode> nodes) {
        if (nodes.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (FrpsNode node : nodes) {
            names.put(node.getId(), node.getName());
        }
        List<PortPool> pools = portPoolMapper.selectList(new LambdaQueryWrapper<PortPool>()
                .in(PortPool::getNodeId, names.keySet()));
        List<PoolOwner> result = new ArrayList<>();
        for (PortPool pool : pools) {
            result.add(new PoolOwner(pool, names.get(pool.getNodeId())));
        }
        return result;
    }

    private void addPort(Set<Integer> ports, Integer port) {
        if (port != null) {
            ports.add(port);
        }
    }

    private boolean isLocalAdmin(String adminAddr) {
        if (!StringUtils.hasText(adminAddr)) {
            return false;
        }
        String value = adminAddr.trim().toLowerCase(Locale.ROOT);
        return value.equals("localhost")
                || value.equals("::1")
                || value.equals("0.0.0.0")
                || value.startsWith("127.");
    }

    private record PoolOwner(PortPool pool, String nodeName) {
    }
}
