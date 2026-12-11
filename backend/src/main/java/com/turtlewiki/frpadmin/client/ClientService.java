package com.turtlewiki.frpadmin.client;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.AuthUtil;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.node.FrpsNode;
import com.turtlewiki.frpadmin.node.FrpsNodeMapper;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import com.turtlewiki.frpadmin.user.SysUser;
import com.turtlewiki.frpadmin.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClientService {

    private final FrpClientMapper clientMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpsNodeMapper nodeMapper;
    private final SysUserMapper userMapper;
    private final AuditService auditService;

    public List<ClientDtos.Response> list(String keyword) {
        LambdaQueryWrapper<FrpClient> query = new LambdaQueryWrapper<>();
        if (!AuthUtil.isAdmin()) {
            query.eq(FrpClient::getUserId, AuthUtil.userId());
        }
        if (StringUtils.hasText(keyword)) {
            query.like(FrpClient::getName, keyword.trim());
        }
        query.orderByDesc(FrpClient::getId);
        List<FrpClient> clients = clientMapper.selectList(query);
        if (clients.isEmpty()) {
            return List.of();
        }

        Set<Long> clientIds = clients.stream().map(FrpClient::getId).collect(Collectors.toSet());
        Map<Long, long[]> countMap = new HashMap<>();
        List<Tunnel> tunnels = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .in(Tunnel::getClientId, clientIds));
        for (Tunnel tunnel : tunnels) {
            long[] counts = countMap.computeIfAbsent(tunnel.getClientId(), key -> new long[2]);
            counts[0]++;
            if ("ONLINE".equals(tunnel.getRuntimeStatus())) {
                counts[1]++;
            }
        }

        Set<Long> nodeIds = clients.stream().map(FrpClient::getNodeId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> nodeNames = nodeIds.isEmpty() ? Map.of()
                : nodeMapper.selectBatchIds(nodeIds).stream()
                .collect(Collectors.toMap(FrpsNode::getId, FrpsNode::getName));

        Set<Long> userIds = clients.stream().map(FrpClient::getUserId).collect(Collectors.toSet());
        Map<Long, String> usernames = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SysUser::getId, SysUser::getUsername));

        return clients.stream().map(client -> {
            long[] counts = countMap.getOrDefault(client.getId(), new long[2]);
            return toResponse(client, counts[0], counts[1],
                    nodeNames.get(client.getNodeId()), usernames.get(client.getUserId()));
        }).toList();
    }

    public ClientDtos.Response get(Long id) {
        FrpClient client = requireOwned(id);
        return toResponse(client);
    }

    @Transactional
    public ClientDtos.Response create(ClientDtos.CreateRequest request) {
        FrpsNode node = nodeMapper.selectById(request.nodeId());
        if (node == null) {
            throw new BizException(404, "节点不存在");
        }
        String name = request.name().trim();
        long exists = clientMapper.selectCount(new LambdaQueryWrapper<FrpClient>()
                .eq(FrpClient::getUserId, AuthUtil.userId())
                .eq(FrpClient::getName, name));
        if (exists > 0) {
            throw new BizException(409, "客户端名称已存在");
        }

        FrpClient client = new FrpClient();
        client.setUserId(AuthUtil.userId());
        client.setNodeId(request.nodeId());
        client.setName(name);
        client.setStatus("UNKNOWN");
        clientMapper.insert(client);

        auditService.log("CLIENT_CREATE", "CLIENT", client.getId(),
                Map.of("name", client.getName(), "nodeId", request.nodeId()));
        SysUser user = userMapper.selectById(client.getUserId());
        return toResponse(client, 0, 0, node.getName(),
                user == null ? null : user.getUsername());
    }

    @Transactional
    public ClientDtos.Response update(Long id, ClientDtos.UpdateRequest request) {
        FrpClient client = requireOwned(id);
        String name = request.name().trim();
        long exists = clientMapper.selectCount(new LambdaQueryWrapper<FrpClient>()
                .eq(FrpClient::getUserId, client.getUserId())
                .eq(FrpClient::getName, name)
                .ne(FrpClient::getId, id));
        if (exists > 0) {
            throw new BizException(409, "客户端名称已存在");
        }

        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, id)
                .set(FrpClient::getName, name)
                .set(FrpClient::getUpdatedAt, System.currentTimeMillis()));
        auditService.log("CLIENT_UPDATE", "CLIENT", id, Map.of("name", name));
        return get(id);
    }

    @Transactional
    public void delete(Long id) {
        FrpClient client = requireOwned(id);
        long tunnels = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getClientId, id));
        if (tunnels > 0) {
            throw new BizException(409, "该客户端下仍有隧道，请先删除隧道");
        }
        clientMapper.deleteById(id);
        auditService.log("CLIENT_DELETE", "CLIENT", id, Map.of("name", client.getName()));
    }

    public FrpClient requireOwned(Long id) {
        FrpClient client = clientMapper.selectById(id);
        if (client == null) {
            throw new BizException(404, "客户端不存在");
        }
        if (!AuthUtil.isAdmin() && !client.getUserId().equals(AuthUtil.userId())) {
            throw new BizException(404, "客户端不存在");
        }
        return client;
    }

    /** 安装 token 已授权，不再校验当前登录用户。 */
    public FrpClient getEntity(Long id) {
        FrpClient client = clientMapper.selectById(id);
        if (client == null) {
            throw new BizException(404, "客户端不存在");
        }
        return client;
    }

    private ClientDtos.Response toResponse(FrpClient client) {
        List<Tunnel> tunnels = tunnelMapper.selectList(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getClientId, client.getId()));
        long online = tunnels.stream().filter(t -> "ONLINE".equals(t.getRuntimeStatus())).count();
        String nodeName = null;
        if (client.getNodeId() != null) {
            FrpsNode node = nodeMapper.selectById(client.getNodeId());
            nodeName = node == null ? null : node.getName();
        }
        SysUser user = userMapper.selectById(client.getUserId());
        return toResponse(client, tunnels.size(), online, nodeName, user == null ? null : user.getUsername());
    }

    private ClientDtos.Response toResponse(FrpClient client, long tunnelCount, long onlineTunnelCount,
                                           String nodeName, String username) {
        return new ClientDtos.Response(
                client.getId(),
                client.getUserId(),
                username,
                client.getNodeId(),
                nodeName,
                client.getName(),
                client.getStatus(),
                StringUtils.hasText(client.getAgentKeyHash()),
                client.getAgentMessage(),
                client.getAgentAppliedAt(),
                client.getVersion(),
                client.getLastSeenIp(),
                tunnelCount,
                onlineTunnelCount,
                client.getLastSeenAt(),
                client.getCreatedAt());
    }
}
