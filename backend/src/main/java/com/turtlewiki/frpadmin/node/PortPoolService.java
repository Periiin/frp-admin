package com.turtlewiki.frpadmin.node;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.settings.SettingsService;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PortPoolService {

    private final PortPoolMapper portPoolMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpsNodeMapper nodeMapper;
    private final SettingsService settingsService;
    private final AuditService auditService;
    private final NodePortConflictService portConflictService;

    public List<PortPoolDtos.Response> listByNode(Long nodeId) {
        requireNode(nodeId);
        return portPoolMapper.selectList(new LambdaQueryWrapper<PortPool>()
                        .eq(PortPool::getNodeId, nodeId)
                        .orderByAsc(PortPool::getStartPort))
                .stream().map(PortPoolDtos.Response::from).toList();
    }

    public List<PortPool> listEnabledByNode(Long nodeId) {
        return portPoolMapper.selectList(new LambdaQueryWrapper<PortPool>()
                .eq(PortPool::getNodeId, nodeId)
                .eq(PortPool::getEnabled, 1)
                .orderByAsc(PortPool::getStartPort));
    }

    @Transactional
    public PortPoolDtos.Response create(Long nodeId, PortPoolDtos.Request request) {
        requireNode(nodeId);
        validateRange(nodeId, request.startPort(), request.endPort(), null);
        portConflictService.validatePoolRange(nodeId, request.startPort(), request.endPort());

        PortPool pool = new PortPool();
        pool.setNodeId(nodeId);
        pool.setStartPort(request.startPort());
        pool.setEndPort(request.endPort());
        pool.setEnabled(request.enabled() == null || request.enabled() ? 1 : 0);
        pool.setRemark(StringUtils.hasText(request.remark()) ? request.remark().trim() : null);
        portPoolMapper.insert(pool);

        auditService.log("PORT_POOL_CREATE", "PORT_POOL", pool.getId(),
                Map.of("nodeId", nodeId, "range", request.startPort() + "-" + request.endPort()));
        return PortPoolDtos.Response.from(pool);
    }

    @Transactional
    public PortPoolDtos.Response update(Long id, PortPoolDtos.Request request) {
        PortPool pool = require(id);
        validateRange(pool.getNodeId(), request.startPort(), request.endPort(), id);
        portConflictService.validatePoolRange(pool.getNodeId(), request.startPort(), request.endPort());

        long usedInOldRange = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, pool.getNodeId())
                .ge(Tunnel::getRemotePort, pool.getStartPort())
                .le(Tunnel::getRemotePort, pool.getEndPort()));
        if (usedInOldRange > 0) {
            boolean disabling = request.enabled() != null && !request.enabled();
            long usedInNewRange = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                    .eq(Tunnel::getNodeId, pool.getNodeId())
                    .ge(Tunnel::getRemotePort, request.startPort())
                    .le(Tunnel::getRemotePort, request.endPort()));
            if (disabling || usedInNewRange < usedInOldRange) {
                throw new BizException(409, "端口池内已有隧道占用端口，不能缩小范围或禁用");
            }
        }

        portPoolMapper.update(null, new LambdaUpdateWrapper<PortPool>()
                .eq(PortPool::getId, id)
                .set(PortPool::getStartPort, request.startPort())
                .set(PortPool::getEndPort, request.endPort())
                .set(PortPool::getEnabled,
                        request.enabled() == null ? pool.getEnabled() : (request.enabled() ? 1 : 0))
                .set(PortPool::getRemark,
                        request.remark() == null ? pool.getRemark() : (request.remark().isBlank() ? null : request.remark().trim())));

        auditService.log("PORT_POOL_UPDATE", "PORT_POOL", id,
                Map.of("nodeId", pool.getNodeId(), "range", request.startPort() + "-" + request.endPort()));
        return PortPoolDtos.Response.from(portPoolMapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        PortPool pool = require(id);
        long used = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, pool.getNodeId())
                .ge(Tunnel::getRemotePort, pool.getStartPort())
                .le(Tunnel::getRemotePort, pool.getEndPort()));
        if (used > 0) {
            throw new BizException(409, "该端口池内仍有隧道占用，无法删除");
        }
        portPoolMapper.deleteById(id);
        auditService.log("PORT_POOL_DELETE", "PORT_POOL", id,
                Map.of("nodeId", pool.getNodeId(),
                        "range", pool.getStartPort() + "-" + pool.getEndPort()));
    }

    public PortPoolDtos.UsageResponse usage(Long nodeId) {
        requireNode(nodeId);
        List<PortPoolDtos.Response> pools = portPoolMapper.selectList(new LambdaQueryWrapper<PortPool>()
                        .eq(PortPool::getNodeId, nodeId)
                        .orderByAsc(PortPool::getStartPort))
                .stream().map(PortPoolDtos.Response::from).toList();
        List<Integer> usedPorts = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                        .eq(Tunnel::getNodeId, nodeId)
                        .isNotNull(Tunnel::getRemotePort)
                        .orderByAsc(Tunnel::getRemotePort))
                .stream().map(Tunnel::getRemotePort).toList();
        return new PortPoolDtos.UsageResponse(pools, usedPorts);
    }

    /**
     * 从启用的端口池中找到第一个可用端口；敏感端口和已占用端口会被跳过。
     */
    public Integer nextAvailablePort(Long nodeId) {
        List<PortPool> pools = listEnabledByNode(nodeId);
        if (pools.isEmpty()) {
            return null;
        }
        Set<Integer> used = new HashSet<>();
        tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                        .eq(Tunnel::getNodeId, nodeId)
                        .isNotNull(Tunnel::getRemotePort))
                .forEach(tunnel -> used.add(tunnel.getRemotePort()));
        Set<Integer> sensitive = settingsService.getSensitivePorts();
        for (PortPool pool : pools) {
            for (int port = pool.getStartPort(); port <= pool.getEndPort(); port++) {
                if (!sensitive.contains(port) && !used.contains(port)) {
                    return port;
                }
            }
        }
        return null;
    }

    /**
     * 手填端口时校验：在启用端口池内、非敏感端口、未被占用。
     */
    public void validateAssignablePort(Long nodeId, Integer port) {
        if (port == null) {
            throw new BizException("端口不能为空");
        }
        if (settingsService.getSensitivePorts().contains(port)) {
            throw new BizException(400, "端口 " + port + " 是敏感端口，不能使用");
        }
        boolean inPool = listEnabledByNode(nodeId).stream()
                .anyMatch(pool -> port >= pool.getStartPort() && port <= pool.getEndPort());
        if (!inPool) {
            throw new BizException(400, "端口 " + port + " 不在启用的端口池内");
        }
        long used = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, nodeId)
                .eq(Tunnel::getRemotePort, port));
        if (used > 0) {
            throw new BizException(409, "端口 " + port + " 已被占用");
        }
    }

    public PortPool require(Long id) {
        PortPool pool = portPoolMapper.selectById(id);
        if (pool == null) {
            throw new BizException(404, "端口池不存在");
        }
        return pool;
    }

    private void requireNode(Long nodeId) {
        if (nodeMapper.selectById(nodeId) == null) {
            throw new BizException(404, "节点不存在");
        }
    }

    private void validateRange(Long nodeId, Integer start, Integer end, Long excludeId) {
        if (start == null || end == null || start < 1 || end > 65535 || start > end) {
            throw new BizException("端口区间不合法");
        }
        // 敏感端口允许落在端口池内，但生成 allowPorts 时会被剔除，分配时也会跳过
        List<PortPool> existing = portPoolMapper.selectList(new LambdaQueryWrapper<PortPool>()
                .eq(PortPool::getNodeId, nodeId));
        for (PortPool pool : existing) {
            if (excludeId != null && excludeId.equals(pool.getId())) {
                continue;
            }
            boolean overlap = start <= pool.getEndPort() && end >= pool.getStartPort();
            if (overlap) {
                throw new BizException(409, "与已有端口池 " + pool.getStartPort() + "-"
                        + pool.getEndPort() + " 重叠");
            }
        }
    }
}
