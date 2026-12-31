package com.turtlewiki.frpadmin.node;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class NodeService {

    private final FrpsNodeMapper nodeMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpClientMapper clientMapper;
    private final PortPoolMapper portPoolMapper;
    private final FrpsConfigService configService;
    private final FrpsAdminClient adminClient;
    private final CryptoService cryptoService;
    private final AuditService auditService;
    private final NodePortConflictService portConflictService;

    public List<NodeDtos.Response> list() {
        return nodeMapper.selectList(new LambdaQueryWrapper<FrpsNode>()
                        .orderByAsc(FrpsNode::getId))
                .stream().map(this::toResponse).toList();
    }

    public NodeDtos.Response get(Long id) {
        return toResponse(require(id));
    }

    public List<NodeDtos.Option> options() {
        return nodeMapper.selectList(new LambdaQueryWrapper<FrpsNode>()
                        .orderByAsc(FrpsNode::getId))
                .stream()
                .map(node -> new NodeDtos.Option(node.getId(), node.getName(),
                        node.getServerAddr(), node.getSubdomainHost(), node.getStatus()))
                .toList();
    }

    @Transactional
    public NodeDtos.CreatedResponse create(NodeDtos.CreateRequest request) {
        String token = CryptoService.randomToken();
        String adminPassword = CryptoService.randomPassword(16);
        boolean applyEnabled = Boolean.TRUE.equals(request.applyEnabled());
        if (applyEnabled) {
            ensureSingleApplyNode(null);
        }
        portConflictService.validateNodePorts(null, request.adminAddr().trim(),
                request.bindPort(), request.adminPort(), request.vhostHttpPort());

        FrpsNode node = new FrpsNode();
        node.setName(request.name().trim());
        node.setServerAddr(request.serverAddr().trim());
        node.setBindPort(request.bindPort());
        node.setAdminAddr(request.adminAddr().trim());
        node.setAdminPort(request.adminPort());
        node.setAdminUser("admin");
        node.setAdminPasswordCipher(cryptoService.encrypt(adminPassword));
        node.setTokenCipher(cryptoService.encrypt(token));
        node.setVhostHttpPort(request.vhostHttpPort());
        node.setSubdomainHost(request.subdomainHost().trim().toLowerCase());
        node.setApplyEnabled(applyEnabled ? 1 : 0);
        node.setStatus("UNKNOWN");
        nodeMapper.insert(node);

        auditService.log("NODE_CREATE", "NODE", node.getId(), Map.of("name", node.getName()));
        return new NodeDtos.CreatedResponse(toResponse(node), token, adminPassword);
    }

    @Transactional
    public NodeDtos.Response update(Long id, NodeDtos.UpdateRequest request) {
        FrpsNode node = require(id);
        boolean currentApply = node.getApplyEnabled() == null || node.getApplyEnabled() == 1;
        boolean applyEnabled = request.applyEnabled() == null ? currentApply : request.applyEnabled();
        if (applyEnabled) {
            ensureSingleApplyNode(id);
        }
        portConflictService.validateNodePorts(id, request.adminAddr().trim(),
                request.bindPort(), request.adminPort(), request.vhostHttpPort());
        nodeMapper.update(null, new LambdaUpdateWrapper<FrpsNode>()
                .eq(FrpsNode::getId, id)
                .set(FrpsNode::getName, request.name().trim())
                .set(FrpsNode::getServerAddr, request.serverAddr().trim())
                .set(FrpsNode::getBindPort, request.bindPort())
                .set(FrpsNode::getAdminAddr, request.adminAddr().trim())
                .set(FrpsNode::getAdminPort, request.adminPort())
                .set(FrpsNode::getVhostHttpPort, request.vhostHttpPort())
                .set(FrpsNode::getSubdomainHost, request.subdomainHost().trim().toLowerCase())
                .set(FrpsNode::getApplyEnabled, applyEnabled ? 1 : 0)
                .set(FrpsNode::getUpdatedAt, System.currentTimeMillis()));

        auditService.log("NODE_UPDATE", "NODE", id, Map.of("name", request.name()));
        return toResponse(require(id));
    }

    @Transactional
    public void delete(Long id) {
        FrpsNode node = require(id);
        long tunnels = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getNodeId, id));
        if (tunnels > 0) {
            throw new BizException(409, "该节点下仍有隧道，无法删除");
        }
        long clients = clientMapper.selectCount(new LambdaQueryWrapper<FrpClient>()
                .eq(FrpClient::getNodeId, id));
        if (clients > 0) {
            throw new BizException(409, "该节点下仍有客户端，请先删除客户端");
        }
        portPoolMapper.delete(new LambdaQueryWrapper<PortPool>().eq(PortPool::getNodeId, id));
        nodeMapper.deleteById(id);
        auditService.log("NODE_DELETE", "NODE", id, Map.of("name", node.getName()));
    }

    public NodeDtos.TestResponse test(Long id) {
        FrpsNode node = require(id);
        try {
            FrpsAdminClient.ServerInfo info = adminClient.serverInfo(node);
            updateStatus(id, "ONLINE", info.version());
            return new NodeDtos.TestResponse(true, info.version(), info.latencyMs(), "连接成功");
        } catch (BizException e) {
            updateStatus(id, "OFFLINE", null);
            return new NodeDtos.TestResponse(false, null, 0, e.getMessage());
        }
    }

    public NodeDtos.TokenResponse rotateToken(Long id) {
        FrpsNode node = require(id);
        String token = CryptoService.randomToken();
        nodeMapper.update(null, new LambdaUpdateWrapper<FrpsNode>()
                .eq(FrpsNode::getId, id)
                .set(FrpsNode::getTokenCipher, cryptoService.encrypt(token))
                .set(FrpsNode::getUpdatedAt, System.currentTimeMillis()));
        auditService.log("NODE_ROTATE_TOKEN", "NODE", id, Map.of("name", node.getName()));
        return new NodeDtos.TokenResponse(token);
    }

    public String preview(Long id) {
        return configService.render(require(id));
    }

    public NodeDtos.DeployScriptResponse deployScript(Long id) {
        FrpsNode node = require(id);
        if (node.getApplyEnabled() != null && node.getApplyEnabled() == 1) {
            throw new BizException(400, "自动下发节点无需手动部署脚本");
        }
        String logPath = "/var/log/frp/frps-node-" + node.getId() + ".log";
        String config = configService.render(node)
                .replace("log.to = \"/var/log/frp/frps.log\"",
                        "log.to = \"" + logPath + "\"");
        String serviceName = "frps-node-" + node.getId();
        String configPath = "/etc/frp/" + serviceName + ".toml";
        String template = """
                #!/usr/bin/env bash
                set -euo pipefail

                if [ "$(id -u)" -ne 0 ]; then
                  echo "请使用 root 或 sudo 执行本脚本" >&2
                  exit 1
                fi

                CONF="{{CONF_PATH}}"
                SERVICE="{{SERVICE}}"
                LOG="{{LOG_PATH}}"

                command -v systemctl >/dev/null 2>&1 || { echo "需要 systemd" >&2; exit 1; }
                [ -x /usr/local/bin/frps ] || { echo "未找到 /usr/local/bin/frps" >&2; exit 1; }

                id -u frp >/dev/null 2>&1 || useradd -r -s /usr/sbin/nologin frp
                install -d -m 750 /etc/frp
                chown root:frp /etc/frp
                chmod 2750 /etc/frp
                install -d -o frp -g frp -m 755 /var/log/frp

                cat > "$CONF" <<'FRPS_TOML_EOF'
                {{CONFIG}}FRPS_TOML_EOF

                chown root:frp "$CONF"
                chmod 640 "$CONF"
                /usr/local/bin/frps verify -c "$CONF"

                cat > "/etc/systemd/system/${SERVICE}.service" <<UNIT
                [Unit]
                Description=frp server node {{NODE_ID}}
                After=network.target

                [Service]
                Type=simple
                User=frp
                Group=frp
                ExecStart=/usr/local/bin/frps -c $CONF
                Restart=always
                RestartSec=5
                LimitNOFILE=65535
                NoNewPrivileges=true
                PrivateTmp=true

                [Install]
                WantedBy=multi-user.target
                UNIT

                systemctl daemon-reload
                systemctl enable --now "$SERVICE"
                systemctl status "$SERVICE" --no-pager
                """;
        String content = template
                .replace("{{CONFIG}}", config)
                .replace("{{NODE_ID}}", String.valueOf(node.getId()))
                .replace("{{SERVICE}}", serviceName)
                .replace("{{CONF_PATH}}", configPath)
                .replace("{{LOG_PATH}}", logPath);
        auditService.log("NODE_DEPLOY_SCRIPT", "NODE", id,
                Map.of("service", serviceName));
        return new NodeDtos.DeployScriptResponse(serviceName, configPath, logPath, content);
    }

    public NodeDtos.ApplyResponse apply(Long id, NodeDtos.ApplyRequest request) {
        String reason = request.reason() == null ? "" : request.reason();
        try {
            NodeDtos.ApplyResponse response = configService.apply(id, reason,
                    StpUtil.getLoginIdAsLong());
            auditService.log("NODE_APPLY", "NODE", id, Map.of("reason", reason));
            return response;
        } catch (RuntimeException e) {
            auditService.log("NODE_APPLY_FAILED", "NODE", id, Map.of(
                    "reason", reason,
                    "error", e.getMessage() == null ? "unknown" : e.getMessage()));
            throw e;
        }
    }

    public List<NodeDtos.HistoryResponse> history(Long id) {
        require(id);
        return configService.history(id);
    }

    public FrpsNode require(Long id) {
        FrpsNode node = nodeMapper.selectById(id);
        if (node == null) {
            throw new BizException(404, "节点不存在");
        }
        return node;
    }

    private void ensureSingleApplyNode(Long excludeId) {
        LambdaQueryWrapper<FrpsNode> query = new LambdaQueryWrapper<FrpsNode>()
                .eq(FrpsNode::getApplyEnabled, 1);
        if (excludeId != null) {
            query.ne(FrpsNode::getId, excludeId);
        }
        if (nodeMapper.selectCount(query) > 0) {
            throw new BizException(400, "平台仅支持一个节点开启自动配置下发，其他节点请手动部署 frps.toml");
        }
    }

    private void updateStatus(Long id, String status, String version) {
        nodeMapper.update(null, new LambdaUpdateWrapper<FrpsNode>()
                .eq(FrpsNode::getId, id)
                .set(FrpsNode::getStatus, status)
                .set(FrpsNode::getVersion, version)
                .set(FrpsNode::getLastCheckedAt, System.currentTimeMillis())
                .set(FrpsNode::getUpdatedAt, System.currentTimeMillis()));
    }

    private NodeDtos.Response toResponse(FrpsNode node) {
        String masked;
        try {
            masked = cryptoService.mask(cryptoService.decrypt(node.getTokenCipher()));
        } catch (Exception e) {
            masked = "****";
        }
        return new NodeDtos.Response(
                node.getId(),
                node.getName(),
                node.getServerAddr(),
                node.getBindPort(),
                node.getAdminAddr(),
                node.getAdminPort(),
                node.getAdminUser(),
                masked,
                node.getVhostHttpPort(),
                node.getSubdomainHost(),
                node.getStatus(),
                node.getVersion(),
                node.getLastCheckedAt(),
                node.getCreatedAt(),
                node.getApplyEnabled() == null || node.getApplyEnabled() == 1);
    }
}
