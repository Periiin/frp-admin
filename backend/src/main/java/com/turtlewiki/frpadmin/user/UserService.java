package com.turtlewiki.frpadmin.user;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.common.PageResult;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import com.turtlewiki.frpadmin.quota.QuotaService;
import com.turtlewiki.frpadmin.tunnel.Tunnel;
import com.turtlewiki.frpadmin.tunnel.TunnelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserService {

    private final SysUserMapper userMapper;
    private final TunnelMapper tunnelMapper;
    private final FrpClientMapper clientMapper;
    private final PasswordEncoder passwordEncoder;
    private final QuotaService quotaService;
    private final AuditService auditService;

    public PageResult<UserDtos.Response> page(int page, int size, String keyword) {
        Page<SysUser> pager = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 100));
        LambdaQueryWrapper<SysUser> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            query.and(wrapper -> wrapper
                    .like(SysUser::getUsername, keyword)
                    .or()
                    .like(SysUser::getDisplayName, keyword));
        }
        query.orderByDesc(SysUser::getId);
        Page<SysUser> result = userMapper.selectPage(pager, query);
        return new PageResult<>(
                result.getRecords().stream().map(UserDtos.Response::from).toList(),
                result.getTotal(),
                pager.getCurrent(),
                pager.getSize());
    }

    public UserDtos.Response create(UserDtos.CreateRequest request) {
        long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, request.username()));
        if (exists > 0) {
            throw new BizException(409, "用户名已存在");
        }
        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(StringUtils.hasText(request.displayName())
                ? request.displayName().trim() : request.username());
        user.setRole(StringUtils.hasText(request.role()) ? request.role() : "USER");
        user.setStatus("ACTIVE");
        user.setMaxTunnels(request.maxTunnels() == null ? 20 : request.maxTunnels());
        user.setMaxPorts(request.maxPorts() == null ? 20 : request.maxPorts());
        user.setBandwidthLimit(StringUtils.hasText(request.bandwidthLimit())
                ? request.bandwidthLimit().trim() : null);
        user.setMonthlyTrafficMb(request.monthlyTrafficMb() == null ? 0 : request.monthlyTrafficMb());
        userMapper.insert(user);
        auditService.log("USER_CREATE", "USER", user.getId(),
                Map.of("username", user.getUsername(), "role", user.getRole()));
        return UserDtos.Response.from(user);
    }

    public UserDtos.Response update(Long id, UserDtos.UpdateRequest request) {
        SysUser user = require(id);
        String newRole = StringUtils.hasText(request.role()) ? request.role() : user.getRole();
        if (id.equals(StpUtil.getLoginIdAsLong()) && !"ADMIN".equals(newRole)) {
            throw new BizException(400, "不能降级自己的管理员角色");
        }
        ensureAdminRemains(user, newRole, user.getStatus());

        String displayName = request.displayName() == null
                ? user.getDisplayName()
                : (request.displayName().isBlank() ? null : request.displayName().trim());
        Integer maxTunnels = request.maxTunnels() == null ? user.getMaxTunnels() : request.maxTunnels();
        Integer maxPorts = request.maxPorts() == null ? user.getMaxPorts() : request.maxPorts();
        String bandwidthLimit = request.bandwidthLimit() == null
                ? user.getBandwidthLimit()
                : (request.bandwidthLimit().isBlank() ? null : request.bandwidthLimit().trim());
        Integer monthlyTrafficMb = request.monthlyTrafficMb() == null
                ? user.getMonthlyTrafficMb() : request.monthlyTrafficMb();

        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getDisplayName, displayName)
                .set(SysUser::getRole, newRole)
                .set(SysUser::getMaxTunnels, maxTunnels)
                .set(SysUser::getMaxPorts, maxPorts)
                .set(SysUser::getBandwidthLimit, bandwidthLimit)
                .set(SysUser::getMonthlyTrafficMb, monthlyTrafficMb)
                .set(SysUser::getUpdatedAt, System.currentTimeMillis()));

        auditService.log("USER_UPDATE", "USER", id,
                Map.of("username", user.getUsername(), "role", newRole));
        quotaService.checkUserQuota(id);
        return UserDtos.Response.from(userMapper.selectById(id));
    }

    public void updateStatus(Long id, UserDtos.StatusRequest request) {
        SysUser user = require(id);
        if (id.equals(StpUtil.getLoginIdAsLong()) && "DISABLED".equals(request.status())) {
            throw new BizException(400, "不能禁用自己的账号");
        }
        ensureAdminRemains(user, user.getRole(), request.status());

        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getStatus, request.status())
                .set(SysUser::getUpdatedAt, System.currentTimeMillis()));
        auditService.log("USER_STATUS", "USER", id,
                Map.of("username", user.getUsername(), "status", request.status()));
        if ("DISABLED".equals(request.status())) {
            StpUtil.logout(id);
        }
    }

    public UserDtos.ResetPasswordResponse resetPassword(Long id) {
        SysUser user = require(id);
        String password = CryptoService.randomPassword(12);
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getPasswordHash, passwordEncoder.encode(password))
                .set(SysUser::getUpdatedAt, System.currentTimeMillis()));
        auditService.log("USER_RESET_PASSWORD", "USER", id, Map.of("username", user.getUsername()));
        StpUtil.logout(id);
        return new UserDtos.ResetPasswordResponse(password);
    }

    public void delete(Long id) {
        SysUser user = require(id);
        if (id.equals(StpUtil.getLoginIdAsLong())) {
            throw new BizException(400, "不能删除自己的账号");
        }
        long tunnels = tunnelMapper.selectCount(new LambdaQueryWrapper<Tunnel>()
                .eq(Tunnel::getUserId, id));
        if (tunnels > 0) {
            throw new BizException(409, "该用户下仍有隧道，请先删除或转移隧道");
        }
        long clients = clientMapper.selectCount(new LambdaQueryWrapper<FrpClient>()
                .eq(FrpClient::getUserId, id));
        if (clients > 0) {
            throw new BizException(409, "该用户下仍有客户端，请先删除客户端");
        }
        ensureAdminRemains(user, "USER", "DISABLED");
        userMapper.deleteById(id);
        StpUtil.logout(id);
        auditService.log("USER_DELETE", "USER", id, Map.of("username", user.getUsername()));
    }

    public SysUser require(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        return user;
    }

    private void ensureAdminRemains(SysUser target, String newRole, String newStatus) {
        boolean wasActiveAdmin = "ADMIN".equals(target.getRole()) && "ACTIVE".equals(target.getStatus());
        boolean willBeActiveAdmin = "ADMIN".equals(newRole) && "ACTIVE".equals(newStatus);
        if (!wasActiveAdmin || willBeActiveAdmin) {
            return;
        }
        long activeAdmins = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, "ADMIN")
                .eq(SysUser::getStatus, "ACTIVE"));
        if (activeAdmins <= 1) {
            throw new BizException(400, "至少需要保留一个启用的管理员");
        }
    }
}
