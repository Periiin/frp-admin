package com.turtlewiki.frpadmin.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 轻量 schema 迁移：
 * - M2: frp_client.node_id
 * - M3: traffic_sample.cumulative_in / cumulative_out
 * 新库由 schema.sql 直接创建；老库在这里补列。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class SchemaMigrator implements ApplicationRunner {

    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {

            if (!hasColumn(statement, "frp_client", "node_id")) {
                statement.execute("ALTER TABLE frp_client ADD COLUMN node_id INTEGER REFERENCES frps_node(id)");
                log.info("schema migrated: frp_client.node_id added");
            }
            statement.execute("CREATE INDEX IF NOT EXISTS idx_client_node ON frp_client(node_id)");

            if (!hasColumn(statement, "traffic_sample", "cumulative_in")) {
                statement.execute("ALTER TABLE traffic_sample ADD COLUMN cumulative_in INTEGER NOT NULL DEFAULT 0");
                log.info("schema migrated: traffic_sample.cumulative_in added");
            }
            if (!hasColumn(statement, "traffic_sample", "cumulative_out")) {
                statement.execute("ALTER TABLE traffic_sample ADD COLUMN cumulative_out INTEGER NOT NULL DEFAULT 0");
                log.info("schema migrated: traffic_sample.cumulative_out added");
            }

            if (!hasColumn(statement, "sys_user", "monthly_traffic_mb")) {
                statement.execute("ALTER TABLE sys_user ADD COLUMN monthly_traffic_mb INTEGER NOT NULL DEFAULT 0");
                log.info("schema migrated: sys_user.monthly_traffic_mb added");
            }
            if (!hasColumn(statement, "tunnel", "auto_disabled")) {
                statement.execute("ALTER TABLE tunnel ADD COLUMN auto_disabled INTEGER NOT NULL DEFAULT 0");
                log.info("schema migrated: tunnel.auto_disabled added");
            }
            if (!hasColumn(statement, "tunnel", "disabled_reason")) {
                statement.execute("ALTER TABLE tunnel ADD COLUMN disabled_reason TEXT");
                log.info("schema migrated: tunnel.disabled_reason added");
            }
            if (!hasColumn(statement, "tunnel", "auto_disabled_at")) {
                statement.execute("ALTER TABLE tunnel ADD COLUMN auto_disabled_at INTEGER");
                log.info("schema migrated: tunnel.auto_disabled_at added");
            }
            if (!hasColumn(statement, "frp_client", "agent_message")) {
                statement.execute("ALTER TABLE frp_client ADD COLUMN agent_message TEXT");
                log.info("schema migrated: frp_client.agent_message added");
            }
            if (!hasColumn(statement, "frp_client", "agent_applied_at")) {
                statement.execute("ALTER TABLE frp_client ADD COLUMN agent_applied_at INTEGER");
                log.info("schema migrated: frp_client.agent_applied_at added");
            }
            if (!hasColumn(statement, "frps_node", "apply_enabled")) {
                statement.execute("ALTER TABLE frps_node ADD COLUMN apply_enabled INTEGER NOT NULL DEFAULT 1");
                log.info("schema migrated: frps_node.apply_enabled added");
            }
        }
    }

    private boolean hasColumn(Statement statement, String table, String column) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (resultSet.next()) {
                if (column.equalsIgnoreCase(resultSet.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }
}
