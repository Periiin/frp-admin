package com.turtlewiki.frpadmin.domain;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.AuthUtil;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import com.turtlewiki.frpadmin.node.FrpsNode;
import com.turtlewiki.frpadmin.node.FrpsNodeMapper;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class CustomDomainService {

    private static final Pattern LABEL_PATTERN =
            Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final int MAX_DOMAINS_PER_TUNNEL = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CustomDomainMapper domainMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpsNodeMapper nodeMapper;
    private final DomainCertService certService;
    private final AppProperties properties;
    private final AuditService auditService;

    public List<DomainDtos.Response> list(Long tunnelId) {
        requireTunnel(tunnelId);
        return domainMapper.selectList(new LambdaQueryWrapper<CustomDomain>()
                        .eq(CustomDomain::getTunnelId, tunnelId)
                        .orderByAsc(CustomDomain::getId))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public DomainDtos.Response add(Long tunnelId, String rawDomain) {
        Tunnel tunnel = requireTunnel(tunnelId);
        if (!"HTTP".equals(tunnel.getType())) {
            throw new BizException(400, "仅 HTTP 隧道支持自定义域名");
        }
        String domain = normalizeDomain(rawDomain);
        validateReserved(domain);
        long count = domainMapper.selectCount(new LambdaQueryWrapper<CustomDomain>()
                .eq(CustomDomain::getTunnelId, tunnelId));
        if (count >= MAX_DOMAINS_PER_TUNNEL) {
            throw new BizException(400, "每个隧道最多绑定 " + MAX_DOMAINS_PER_TUNNEL + " 个自定义域名");
        }
        long exists = domainMapper.selectCount(new LambdaQueryWrapper<CustomDomain>()
                .eq(CustomDomain::getDomain, domain));
        if (exists > 0) {
            throw new BizException(409, "该域名已被绑定");
        }

        CustomDomain customDomain = new CustomDomain();
        customDomain.setTunnelId(tunnel.getId());
        customDomain.setUserId(tunnel.getUserId());
        customDomain.setDomain(domain);
        customDomain.setVerifyToken(generateToken());
        customDomain.setVerified(0);
        customDomain.setCertStatus("NONE");
        try {
            domainMapper.insert(customDomain);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(409, "该域名已被绑定");
        }
        auditService.log("DOMAIN_ADD", "CUSTOM_DOMAIN", customDomain.getId(),
                Map.of("domain", domain, "tunnelId", tunnelId));
        return toResponse(domainMapper.selectById(customDomain.getId()));
    }

    public DomainDtos.VerifyResponse verify(Long id) {
        CustomDomain customDomain = requireOwnedDomain(id);
        if (customDomain.getVerified() != null && customDomain.getVerified() == 1) {
            return new DomainDtos.VerifyResponse(true, "域名已验证");
        }
        boolean verified = certService.verifyTxt(customDomain.getDomain(), customDomain.getVerifyToken());
        if (!verified) {
            return new DomainDtos.VerifyResponse(false, "未查询到正确的 TXT 记录，请确认记录已生效");
        }
        long now = System.currentTimeMillis();
        domainMapper.update(null, new LambdaUpdateWrapper<CustomDomain>()
                .eq(CustomDomain::getId, id)
                .set(CustomDomain::getVerified, 1)
                .set(CustomDomain::getVerifiedAt, now)
                .set(CustomDomain::getUpdatedAt, now));
        auditService.log("DOMAIN_VERIFY", "CUSTOM_DOMAIN", id,
                Map.of("domain", customDomain.getDomain()));
        return new DomainDtos.VerifyResponse(true, "TXT 验证通过，域名已生效");
    }

    public DomainDtos.Response requestCert(Long id) {
        CustomDomain customDomain = requireOwnedDomain(id);
        Tunnel tunnel = requireTunnel(customDomain.getTunnelId());
        if (!"HTTP".equals(tunnel.getType())) {
            throw new BizException(400, "仅 HTTP 隧道支持自定义域名证书");
        }
        if (customDomain.getVerified() == null || customDomain.getVerified() != 1) {
            throw new BizException(400, "请先完成域名 TXT 验证");
        }
        if (!certService.isCertEnabled()) {
            throw new BizException(400, "证书自动化未启用，请先部署证书辅助脚本并设置 DOMAIN_CERT_ENABLED=true");
        }
        if ("PENDING".equals(customDomain.getCertStatus())) {
            throw new BizException(409, "证书正在签发中，请稍后刷新");
        }
        long now = System.currentTimeMillis();
        domainMapper.update(null, new LambdaUpdateWrapper<CustomDomain>()
                .eq(CustomDomain::getId, id)
                .set(CustomDomain::getCertStatus, "PENDING")
                .set(CustomDomain::getCertError, null)
                .set(CustomDomain::getCertExpiresAt, null)
                .set(CustomDomain::getUpdatedAt, now));
        auditService.log("DOMAIN_CERT_ISSUE", "CUSTOM_DOMAIN", id,
                Map.of("domain", customDomain.getDomain()));
        certService.issueAsync(id, resolveNginxUpstream(tunnel));
        return toResponse(domainMapper.selectById(id));
    }

    private String resolveNginxUpstream(Tunnel tunnel) {
        FrpsNode node = nodeMapper.selectById(tunnel.getNodeId());
        if (node == null) {
            throw new BizException(404, "域名所属节点不存在");
        }
        int port = node.getVhostHttpPort() == null ? 8081 : node.getVhostHttpPort();
        boolean local = node.getApplyEnabled() == null || node.getApplyEnabled() == 1;
        if (local) {
            return "127.0.0.1:" + port;
        }
        String host = node.getServerAddr() == null ? "" : node.getServerAddr().trim();
        if (host.contains("://")) {
            try {
                URI uri = URI.create(host);
                host = uri.getHost() == null ? "" : uri.getHost();
            } catch (IllegalArgumentException e) {
                host = "";
            }
        }
        if (!StringUtils.hasText(host) || host.contains("/") || host.contains(" ")) {
            throw new BizException(400, "节点服务器地址不合法，无法生成 Nginx 反代");
        }
        return host + ":" + port;
    }

    public void delete(Long id) {
        CustomDomain customDomain = requireOwnedDomain(id);
        if ("PENDING".equals(customDomain.getCertStatus())) {
            throw new BizException(409, "证书正在签发中，请稍后再删除");
        }
        if (certService.isCertEnabled()
                && StringUtils.hasText(customDomain.getCertStatus())
                && !"NONE".equals(customDomain.getCertStatus())) {
            certService.removeSync(customDomain);
        }
        domainMapper.deleteById(id);
        certService.clearDomainAlerts(id);
        auditService.log("DOMAIN_DELETE", "CUSTOM_DOMAIN", id,
                Map.of("domain", customDomain.getDomain(), "tunnelId", customDomain.getTunnelId()));
    }

    public void cleanupByTunnel(Long tunnelId) {
        List<CustomDomain> domains = domainMapper.selectList(new LambdaQueryWrapper<CustomDomain>()
                .eq(CustomDomain::getTunnelId, tunnelId));
        for (CustomDomain customDomain : domains) {
            if ("PENDING".equals(customDomain.getCertStatus())) {
                throw new BizException(409, "隧道下有自定义域名正在签发证书，请稍后再删除");
            }
        }
        for (CustomDomain customDomain : domains) {
            if (certService.isCertEnabled()
                    && StringUtils.hasText(customDomain.getCertStatus())
                    && !"NONE".equals(customDomain.getCertStatus())) {
                certService.removeSync(customDomain);
            }
            certService.clearDomainAlerts(customDomain.getId());
        }
        if (!domains.isEmpty()) {
            domainMapper.delete(new LambdaQueryWrapper<CustomDomain>()
                    .eq(CustomDomain::getTunnelId, tunnelId));
        }
    }

    private Tunnel requireTunnel(Long tunnelId) {
        Tunnel tunnel = tunnelMapper.selectById(tunnelId);
        if (tunnel == null) {
            throw new BizException(404, "隧道不存在");
        }
        if (!AuthUtil.isAdmin() && !tunnel.getUserId().equals(AuthUtil.userId())) {
            throw new BizException(404, "隧道不存在");
        }
        return tunnel;
    }

    private CustomDomain requireOwnedDomain(Long id) {
        CustomDomain customDomain = domainMapper.selectById(id);
        if (customDomain == null) {
            throw new BizException(404, "自定义域名不存在");
        }
        if (!AuthUtil.isAdmin() && !customDomain.getUserId().equals(AuthUtil.userId())) {
            throw new BizException(404, "自定义域名不存在");
        }
        return customDomain;
    }

    private String normalizeDomain(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new BizException(400, "请输入域名");
        }
        String domain = raw.trim().toLowerCase(Locale.ROOT);
        while (domain.endsWith(".")) {
            domain = domain.substring(0, domain.length() - 1);
        }
        if (domain.isEmpty() || domain.length() > 253) {
            throw new BizException(400, "域名长度不合法");
        }
        if (domain.contains("/") || domain.contains(":") || domain.contains("*")
                || domain.contains(" ") || domain.contains("@")) {
            throw new BizException(400, "请输入纯域名，例如 blog.example.com");
        }
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) {
            throw new BizException(400, "请输入完整域名，例如 blog.example.com");
        }
        boolean allNumeric = true;
        for (String label : labels) {
            if (!LABEL_PATTERN.matcher(label).matches()) {
                throw new BizException(400, "域名格式不合法");
            }
            if (!label.chars().allMatch(Character::isDigit)) {
                allNumeric = false;
            }
        }
        if (allNumeric) {
            throw new BizException(400, "不能使用 IP 地址，请填写域名");
        }
        return domain;
    }

    private void validateReserved(String domain) {
        if ("localhost".equals(domain) || domain.endsWith(".localhost") || domain.endsWith(".local")) {
            throw new BizException(400, "该域名不可用于自定义域名");
        }
        if (StringUtils.hasText(properties.getPublicBaseUrl())) {
            try {
                String host = URI.create(properties.getPublicBaseUrl().trim()).getHost();
                if (StringUtils.hasText(host) && domain.equalsIgnoreCase(host)) {
                    throw new BizException(400, "不能使用平台自身域名");
                }
            } catch (IllegalArgumentException ignored) {
                // 配置格式错误时忽略
            }
        }
        for (FrpsNode node : nodeMapper.selectList(null)) {
            if (matchesHost(domain, node.getServerAddr())
                    || matchesHost(domain, node.getSubdomainHost())) {
                throw new BizException(400, "不能使用节点域名或子域名后缀");
            }
        }
    }

    private boolean matchesHost(String domain, String rawHost) {
        if (!StringUtils.hasText(rawHost)) {
            return false;
        }
        String host = rawHost.trim().toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return StringUtils.hasText(host) && (domain.equals(host) || domain.endsWith("." + host));
    }

    private String generateToken() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private DomainDtos.Response toResponse(CustomDomain customDomain) {
        return new DomainDtos.Response(
                customDomain.getId(),
                customDomain.getTunnelId(),
                customDomain.getDomain(),
                DomainCertService.VERIFY_PREFIX + customDomain.getDomain(),
                DomainCertService.VERIFY_VALUE_PREFIX + customDomain.getVerifyToken(),
                customDomain.getVerified() != null && customDomain.getVerified() == 1,
                customDomain.getCertStatus(),
                customDomain.getCertExpiresAt(),
                customDomain.getCertError(),
                "https://" + customDomain.getDomain(),
                customDomain.getCreatedAt(),
                customDomain.getUpdatedAt());
    }
}
