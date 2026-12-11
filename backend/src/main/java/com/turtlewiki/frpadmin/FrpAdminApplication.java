package com.turtlewiki.frpadmin;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
@EnableScheduling
@EnableAsync
public class FrpAdminApplication {

    public static void main(String[] args) throws IOException {
        String dbPath = System.getenv().getOrDefault("APP_DB_PATH", "./data/frp-admin.db");
        Path parent = Path.of(dbPath).toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        SpringApplication.run(FrpAdminApplication.class, args);
    }
}
