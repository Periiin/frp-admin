package com.turtlewiki.frpadmin.client;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class AgentTokenService {

    private final FrpClientMapper clientMapper;

    public String generate(Long clientId) {
        String token = CryptoService.randomToken();
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, clientId)
                .set(FrpClient::getAgentKeyHash, hash(token))
                .set(FrpClient::getAgentMessage, null)
                .set(FrpClient::getAgentAppliedAt, null)
                .set(FrpClient::getLastSeenAt, null)
                .set(FrpClient::getLastSeenIp, null)
                .set(FrpClient::getVersion, null)
                .set(FrpClient::getUpdatedAt, System.currentTimeMillis()));
        return token;
    }

    public void clear(Long clientId) {
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, clientId)
                .set(FrpClient::getAgentKeyHash, null)
                .set(FrpClient::getAgentMessage, "disabled")
                .set(FrpClient::getAgentAppliedAt, null)
                .set(FrpClient::getLastSeenAt, null)
                .set(FrpClient::getLastSeenIp, null)
                .set(FrpClient::getVersion, null)
                .set(FrpClient::getUpdatedAt, System.currentTimeMillis()));
    }

    public FrpClient resolve(String token) {
        if (!StringUtils.hasText(token)) {
            throw new BizException(401, "缺少 Agent Token");
        }
        FrpClient client = clientMapper.selectOne(new LambdaQueryWrapper<FrpClient>()
                .eq(FrpClient::getAgentKeyHash, hash(token)));
        if (client == null) {
            throw new BizException(401, "Agent Token 无效");
        }
        return client;
    }

    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
