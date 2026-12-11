package com.turtlewiki.frpadmin.config;

import com.turtlewiki.frpadmin.settings.SettingsService;
import com.turtlewiki.frpadmin.user.SysUser;
import com.turtlewiki.frpadmin.user.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final SysUserMapper userMapper;
    private final SettingsService settingsService;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        settingsService.ensureDefaults();

        if (userMapper.selectCount(null) == 0) {
            SysUser admin = new SysUser();
            admin.setUsername("admin");
            admin.setPasswordHash(passwordEncoder.encode(properties.getAdminInitPassword()));
            admin.setDisplayName("管理员");
            admin.setRole("ADMIN");
            admin.setStatus("ACTIVE");
            admin.setMaxTunnels(200);
            admin.setMaxPorts(200);
            userMapper.insert(admin);
            log.warn("已创建默认管理员 admin，初始密码来自 APP_ADMIN_PASSWORD，请登录后立即修改");
        }
    }
}
