package com.turtlewiki.frpadmin.tunnel;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.client.ClientService;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.common.AuthUtil;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.domain.CustomDomainService;
import com.turtlewiki.frpadmin.monitor.TrafficDailyMapper;
import com.turtlewiki.frpadmin.monitor.TrafficSampleMapper;
import com.turtlewiki.frpadmin.node.FrpsNode;
import com.turtlewiki.frpadmin.node.FrpsNodeMapper;
import com.turtlewiki.frpadmin.node.PortPoolService;
import com.turtlewiki.frpadmin.settings.SettingsService;
import com.turtlewiki.frpadmin.user.SysUser;
import com.turtlewiki.frpadmin.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TunnelService {

    private static final Pattern SUBDOMAIN_PATTERN =
            Pattern.compile("^[a-z0-9]([a-z0-9-]{0,30}[a-z0-9])?$");
    private static final int MAX_INSERT_RETRY = 5;

    private final TunnelMapper tunnelMapper;
    private final FrpClientMapper clientMapper;
    private final FrpsNodeMapper nodeMapper;
    private final SysUserMapper userMapper;
    private final ClientService clientService;
    private final PortPoolService portPoolService;
    private final SettingsService settingsService;
    private final TrafficSampleMapper sampleMapper;
    private final TrafficDailyMapper dailyMapper;
    private final CustomDomainService customDomainService;
    private final AuditService auditService;

    public List<TunnelDtos.Response> list(String type, String status, Long clientId, String keyword) {
        LambdaQueryWrapper<Tunnel> query = new LambdaQueryWrapper<>();
        if (!AuthUtil.isAdmin()) {
            query.eq(Tunnel::getUserId, AuthUtil.userId());
        }
        if (StringUtils.hasText(type)) {
            query.eq(Tunnel::getType, type.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(status)) {
            query.eq(Tunnel::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (clientId != null) {
            query.eq(Tunnel::getClientId, clientId);
        }
        if (StringUtils.hasText(keyword)) {
            query.like(Tunnel::getName, keyword.trim());
        }
        query.orderByDesc(Tunnel::getId);
        List<Tunnel> tunnels = tunnelMapper.selectList(query);
        if (tunnels.isEmpty()) {
            return List.of();
        }

        Set<Long> clientIds = tunnels.stream().map(Tunnel::getClientId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> clientNames = clientIds.isEmpty() ? Map.of()
                : clientMapper.selectBatchIds(clientIds).stream()
                .collect(Collectors.toMap(FrpClient::getId, FrpClient::getName));

        Set<Long> nodeIds = tunnels.stream().map(Tunnel::getNodeId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, FrpsNode> nodes = nodeIds.isEmpty() ? Map.of()
                : nodeMapper.selectBatchIds(nodeIds).stream()
                .collect(Collectors.toMap(FrpsNode::getId, node -> node));

        Set<Long> userIds = tunnels.stream().map(Tunnel::getUserId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> usernames = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SysUser::getId, SysUser::getUsername));

        return tunnels.stream().map(tunnel -> toResponse(tunnel,
                clientNames.get(tunnel.getClientId()),
                nodes.get(tunnel.getNodeId()),
                usernames.get(tunnel.getUserId()))).toList();
    }

    public TunnelDtos.Response get(Long id) {
        Tunnel tunnel = requireOwned(id);
        FrpClient client = tunnel.getClientId() == null ? null
                : clientMapper.selectById(tunnel.getClientId());
        FrpsNode node = tunnel.getNodeId() == null ? null
                : nodeMapper.selectById(tunnel.getNodeId());
        SysUser user = tunnel.getUserId() == null ? null
                : userMapper.selectById(tunnel.getUserId());
        return toResponse(tunnel, client == null ? null : client.getName(), node,
                user == null ? null : user.getUsername());
    }

    @Transactional
    public TunnelDtos.Response create(TunnelDtos.CreateRequest request) {
        FrpClient client = clientService.requireOwned(request.clientId());
        if (client.getNodeId() == null) {
            throw new BizException(400, "客户端未绑定节点，请重新创建客户端");
        }
        FrpsNode node = nodeMapper.selectById(client.getNodeId());
        if (node == null) {
            throw new BizException(404, "客户端绑定的节点不存在");
        }
        String type = request.type().trim().toUpperCase(Locale.ROOT);
        if (!"TCP".equals(type) && !"HTTP".equals(type)) {
            throw new BizException(400, "首版只支持 TCP 和 HTTP 隧道");
        }
        SysUser owner = userMapper.selectById(client.getUserId());
        if (owner == null) {
            throw new BizException(404, "客户端所属用户不存在");
        }
        checkQuota(owner, type);

        String slug = slugify(request.name());
        String baseProxyName = "u" + client.getUserId() + "-" + slug;
        String baseSubdomain = "u" + client.getUserId() + "-" + slug;
        boolean autoPort = "TCP".equals(type) && request.remotePort() == null;
        boolean autoSubdomain = "HTTP".equals(type) && !StringUtils.hasText(request.subdomain());

        Tunnel tunnel = new Tunnel();
        tunnel.setUserId(client.getUserId());
        tunnel.setNodeId(node.getId());
        tunnel.setClientId(client.getId());
        tunnel.setName(request.name().trim());
        tunnel.setProxyName(uniqueProxyName(node.getId(), baseProxyName));
        tunnel.setType(type);
        tunnel.setLocalIp(request.localIp().trim());
        tunnel.setLocalPort(request.localPort());
        tunnel.setEncryption(Boolean.TRUE.equals(request.encryption()) ? 1 : 0);
        tunnel.setCompression(Boolean.TRUE.equals(request.compression()) ? 1 : 0);
        tunnel.setBandwidthLimit(StringUtils.hasText(request.bandwidthLimit())
                ? request.bandwidthLimit().trim() : null);
        tunnel.setAutoDisabled(0);
        tunnel.setStatus("ENABLED");
        tunnel.setRuntimeStatus("UNKNOWN");
        tunnel.setRemark(StringUtils.hasText(request.remark()) ? request.remark().trim() : null);

        if ("TCP".equals(type)) {
            if (request.remotePort() != null) {
                portPoolService.validateAssignablePort(node.getId(), request.remotePort());
                tunnel.setRemotePort(request.remotePort());
            } else {
                Integer port = portPoolService.nextAvailablePort(node.getId());
                if (port == null) {
                    throw new BizException(409, "端口池已用尽，请联系管理员扩容");
                }
                tunnel.setRemotePort(port);
            }
        } else {
            String normalized = normalizeSubdomain(request.subdomain());
            if (StringUtils.hasText(normalized)) {
                validateSubdomain(node.getId(), normalized);
                tunnel.setSubdomain(normalized);
            } else {
                tunnel.setSubdomain(uniqueSubdomain(node.getId(), baseSubdomain));
            }
        }

        insertWithRetry(tunnel, node, type, baseProxyName, baseSubdomain, autoPort, autoSubdomain);
        auditService.log("TUNNEL_CREATE", "TUNNEL", tunnel.getId(),
                Map.of("name", tunnel.getName(), "type", type));
        return get(tunnel.getId());
    }

    @Transactional
    public TunnelDtos.Response update(Long id, TunnelDtos.UpdateRequest request) {
        Tunnel tunnel = requireOwned(id);
        FrpsNode node = nodeMapper.selectById(tunnel.getNodeId());
        if (node == null) {
            throw new BizException(404, "隧道所属节点不存在");
        }

        Integer remotePort = tunnel.getRemotePort();
        String subdomain = tunnel.getSubdomain();
        if ("TCP".equals(tunnel.getType())) {
            if (request.remotePort() != null && !request.remotePort().equals(remotePort)) {
                portPoolService.validateAssignablePort(tunnel.getNodeId(), request.remotePort());
                remotePort = request.remotePort();
            }
        } else if ("HTTP".equals(tunnel.getType())) {
            String normalized = normalizeSubdomain(request.subdomain());
            if (StringUtils.hasText(normalized) && !normalized.equals(subdomain)) {
                validateSubdomain(tunnel.getNodeId(), normalized);
                subdomain = normalized;
            }
        }

        Integer encryption = request.encryption() == null
                ? tunnel.getEncryption() : (request.encryption() ? 1 : 0);
        Integer compression = request.compression() == null
                ? tunnel.getCompression() : (request.compression() ? 1 : 0);
        String bandwidthLimit = request.bandwidthLimit() == null
                ? tunnel.getBandwidthLimit()
                : (request.bandwidthLimit().isBlank() ? null : request.bandwidthLimit().trim());
        String remark = request.remark() == null
                ? tunnel.getRemark()
                : (request.remark().isBlank() ? null : request.remark().trim());

        tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                .eq(Tunnel::getId, id)
                .set(Tunnel::getName, request.name().trim())
                .set(Tunnel::getLocalIp, request.localIp().trim())
                .set(Tunnel::getLocalPort, request.localPort())
                .set(Tunnel::getRemotePort, remotePort)
                .set(Tunnel::getSubdomain, subdomain)
                .set(Tunnel::getEncryption, encryption)
                .set(Tunnel::getCompression, compression)
                .set(Tunnel::getBandwidthLimit, bandwidthLimit)
                .set(Tunnel::getRemark, remark)
                .set(Tunnel::getUpdatedAt, System.currentTimeMillis()));

        auditService.log("TUNNEL_UPDATE", "TUNNEL", id, Map.of("name", request.name()));
        return get(id);
    }

    @Transactional
    public void updateStatus(Long id, TunnelDtos.StatusRequest request) {
        Tunnel tunnel = requireOwned(id);
        if ("ENABLED".equals(request.status())
                && tunnel.getAutoDisabled() != null && tunnel.getAutoDisabled() == 1) {
            throw new BizException(400, "该隧道因流量配额超限被自动停用，请调整配额或等待下月恢复");
        }
        tunnelMapper.update(null, new LambdaUpdateWrapper<Tunnel>()
                .eq(Tunnel::getId, id)
                .set(Tunnel::getStatus, request.status())
                .set(Tunnel::getUpdatedAt, System.currentTimeMillis()));
        auditService.log("TUNNEL_STATUS", "TUNNEL", id, Map.of(
                "name", tunnel.getName(), "status", request.status()));
    }

    @Transactional
    public void delete(Long id) {
        Tunnel tunnel = requireOwned(id);
        customDomainService.cleanupByTunnel(id);
        tunnelMapper.deleteById(id);
        auditService.log("TUNNEL_DELETE", "TUNNEL", id,
                Map.of("name", tunnel.getName(), "type", tunnel.getType()));
    }

    public TunnelDtos.CheckSubdomainResponse checkSubdomain(Long nodeId, String subdomain) {
        if (nodeMapper.selectById(nodeId) == null) {
            throw new BizException(404, "节点不存在");
        }
        String normalized = normalizeSubdomain(subdomain);
        if (!StringUtils.hasText(normalized)) {
            return new TunnelDtos.CheckSubdomainResponse(true, "留空将自动生成");
        }
        if (!SUBDOMAIN_PATTERN.matcher(normalized).matches()) {
            return new TunnelDtos.CheckSubdomainResponse(false,
                    "只能包含小写字母、数字和短横线，长度 1-32");
        }
        if (settingsService.getReservedSubdomains().contains(normalized)) {
            return new TunnelDtos.CheckSubdomainResponse(false, "该子域名是保留词");
        }
        if (subdomainTaken(nodeId, normalized)) {
            return new TunnelDtos.CheckSubdomainResponse(false, "子域名已被占用");
        }
        return new TunnelDtos.CheckSubdomainResponse(true, "可以使用");
    }

    public TunnelDtos.NextPortResponse nextPort(Long nodeId) {
        if (nodeMapper.selectById(nodeId) == null) {
            throw new BizException(404, "节点不存在");
        }
        return new TunnelDtos.NextPortResponse(portPoolService.nextAvailablePort(nodeId));
    }

    public List<TunnelDtos.TrafficPoint> traffic(Long id, String range) {
        Tunnel tunnel = requireOwned(id);
        String normalized = StringUtils.hasText(range)
                ? range.trim().toLowerCase(Locale.ROOT) : "24h";
        if ("24h".equals(normalized)) {
            return traffic24h(tunnel.getId());
        }
        int days = "30d".equals(normalized) ? 30 : 7;
        return trafficDaily(tunnel.getId(), days);
    }

    private List<TunnelDtos.TrafficPoint> traffic24h(Long tunnelId) {
        long bucketMs = 5 * 60 * 1000L;
        long end = System.currentTimeMillis();
        long start = end - 24L * 3600 * 1000;
        long firstBucket = start / bucketMs * bucketMs;

        Map<Long, long[]> buckets = new TreeMap<>();
        for (Map<String, Object> row : sampleMapper.sampleSince(tunnelId, start)) {
            long sampledAt = number(row.get("sampledAt"));
            long bucket = sampledAt / bucketMs * bucketMs;
            long[] values = buckets.computeIfAbsent(bucket, key -> new long[2]);
            values[0] += number(row.get("inBytes"));
            values[1] += number(row.get("outBytes"));
        }

        List<TunnelDtos.TrafficPoint> points = new ArrayList<>();
        for (long bucket = firstBucket; bucket <= end; bucket += bucketMs) {
            long[] values = buckets.getOrDefault(bucket, new long[2]);
            points.add(new TunnelDtos.TrafficPoint(bucket, values[0], values[1]));
        }
        return points;
    }

    private List<TunnelDtos.TrafficPoint> trafficDaily(Long tunnelId, int days) {
        LocalDate today = LocalDate.now();
        String from = today.minusDays(days - 1L).toString();
        Map<String, long[]> byDay = new HashMap<>();
        for (Map<String, Object> row : dailyMapper.dailyByTunnel(tunnelId, from)) {
            byDay.put(String.valueOf(row.get("day")),
                    new long[]{number(row.get("inBytes")), number(row.get("outBytes"))});
        }

        ZoneId zone = ZoneId.systemDefault();
        List<TunnelDtos.TrafficPoint> points = new ArrayList<>(days);
        for (int i = days - 1; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            long[] values = byDay.getOrDefault(date.toString(), new long[2]);
            long time = date.atStartOfDay(zone).toInstant().toEpochMilli();
            points.add(new TunnelDtos.TrafficPoint(time, values[0], values[1]));
        }
        return points;
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    public Tunnel requireOwned(Long id) {
        Tunnel tunnel = tunnelMapper.selectById(id);
        if (tunnel == null) {
            throw new BizException(404, "隧道不存在");
        }
        if (!AuthUtil.isAdmin() && !tunnel.getUserId().equals(AuthUtil.userId())) {
            throw new BizException(404, "隧道不存在");
        }
        return tunnel;
    }

    private void checkQuota(SysUser owner, String type) {
        int maxTunnels = owner.getMaxTunnels() == null ? 20 : owner.getMaxTunnels();
        long tunnelCount = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getUserId, owner.getId()));
        if (tunnelCount >= maxTunnels) {
            throw new BizException(400, "隧道数量已达上限（" + maxTunnels + "）");
        }
        if ("TCP".equals(type)) {
            int maxPorts = owner.getMaxPorts() == null ? 20 : owner.getMaxPorts();
            long portCount = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                    .eq(Tunnel::getUserId, owner.getId())
                    .isNotNull(Tunnel::getRemotePort));
            if (portCount >= maxPorts) {
                throw new BizException(400, "远程端口数量已达上限（" + maxPorts + "）");
            }
        }
        int monthlyQuotaMb = owner.getMonthlyTrafficMb() == null ? 0 : owner.getMonthlyTrafficMb();
        if (monthlyQuotaMb > 0) {
            long usage = dailyMapper.monthUsageByUser(owner.getId(),
                    LocalDate.now().withDayOfMonth(1).toString());
            if (usage >= monthlyQuotaMb * 1024L * 1024L) {
                throw new BizException(400, "本月流量配额已超限，无法创建新隧道");
            }
        }
    }

    private void insertWithRetry(Tunnel tunnel, FrpsNode node, String type,
                                 String baseProxyName, String baseSubdomain,
                                 boolean autoPort, boolean autoSubdomain) {
        for (int attempt = 0; attempt < MAX_INSERT_RETRY; attempt++) {
            try {
                tunnelMapper.insert(tunnel);
                return;
            } catch (DataIntegrityViolationException e) {
                if (attempt == MAX_INSERT_RETRY - 1) {
                    throw new BizException(409, "端口、子域名或代理名冲突，请重试");
                }
                if (autoPort && "TCP".equals(type)) {
                    Integer port = portPoolService.nextAvailablePort(node.getId());
                    if (port == null) {
                        throw new BizException(409, "端口池已用尽，请联系管理员扩容");
                    }
                    tunnel.setRemotePort(port);
                }
                if (autoSubdomain && "HTTP".equals(type)) {
                    tunnel.setSubdomain(uniqueSubdomain(node.getId(), baseSubdomain));
                }
                tunnel.setProxyName(uniqueProxyName(node.getId(), baseProxyName));
            }
        }
    }

    private String uniqueProxyName(Long nodeId, String base) {
        for (int i = 0; i < 50; i++) {
            String candidate = i == 0 ? base : base + "-" + i;
            long count = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                    .eq(Tunnel::getNodeId, nodeId)
                    .eq(Tunnel::getProxyName, candidate));
            if (count == 0) {
                return candidate;
            }
        }
        throw new BizException(409, "隧道名称冲突过多，请换一个名称");
    }

    private String uniqueSubdomain(Long nodeId, String base) {
        for (int i = 0; i < 50; i++) {
            String candidate = withSuffix(base, i);
            if (!subdomainTaken(nodeId, candidate)) {
                return candidate;
            }
        }
        throw new BizException(409, "子域名冲突过多，请换一个名称");
    }

    private void validateSubdomain(Long nodeId, String subdomain) {
        if (!SUBDOMAIN_PATTERN.matcher(subdomain).matches()) {
            throw new BizException(400, "子域名只能包含小写字母、数字和短横线，长度 1-32");
        }
        if (settingsService.getReservedSubdomains().contains(subdomain)) {
            throw new BizException(400, "子域名 " + subdomain + " 是保留词");
        }
        if (subdomainTaken(nodeId, subdomain)) {
            throw new BizException(409, "子域名 " + subdomain + " 已被占用");
        }
    }

    private boolean subdomainTaken(Long nodeId, String subdomain) {
        return tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, nodeId)
                .eq(Tunnel::getSubdomain, subdomain)) > 0;
    }

    private String normalizeSubdomain(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : "";
    }

    private String withSuffix(String base, int index) {
        if (index == 0) {
            return base;
        }
        String suffix = "-" + index;
        int maxBaseLength = 32 - suffix.length();
        String trimmed = base.length() > maxBaseLength ? base.substring(0, maxBaseLength) : base;
        return trimmed + suffix;
    }

    private String slugify(String name) {
        String slug = name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() > 20) {
            slug = slug.substring(0, 20).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "tunnel" : slug;
    }

    private TunnelDtos.Response toResponse(Tunnel tunnel, String clientName,
                                           FrpsNode node, String username) {
        String accessAddress = null;
        if (node != null) {
            if ("TCP".equals(tunnel.getType()) && tunnel.getRemotePort() != null) {
                accessAddress = node.getServerAddr() + ":" + tunnel.getRemotePort();
            } else if ("HTTP".equals(tunnel.getType()) && StringUtils.hasText(tunnel.getSubdomain())) {
                accessAddress = "https://" + tunnel.getSubdomain() + "." + node.getSubdomainHost();
            }
        }
        return new TunnelDtos.Response(
                tunnel.getId(),
                tunnel.getUserId(),
                username,
                tunnel.getClientId(),
                clientName,
                tunnel.getNodeId(),
                node == null ? null : node.getName(),
                tunnel.getName(),
                tunnel.getProxyName(),
                tunnel.getType(),
                tunnel.getLocalIp(),
                tunnel.getLocalPort(),
                tunnel.getRemotePort(),
                tunnel.getSubdomain(),
                accessAddress,
                tunnel.getEncryption(),
                tunnel.getCompression(),
                tunnel.getBandwidthLimit(),
                tunnel.getAutoDisabled() == null ? 0 : tunnel.getAutoDisabled(),
                tunnel.getDisabledReason(),
                tunnel.getStatus(),
                tunnel.getRuntimeStatus(),
                tunnel.getLastOnlineAt(),
                tunnel.getRemark(),
                tunnel.getCreatedAt());
    }
}
