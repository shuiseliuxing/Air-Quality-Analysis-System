package com.sslx.aqas;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class DatabaseConnectionTests {

    private static final String USERS_TABLE = "users";

    private static final String ADMIN_USERNAME = "admin";

    private static final List<String> USERNAME_CANDIDATES =
            List.of("username", "user_name", "userName", "login_name", "account", "name");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("数据库连通性 - 能获取有效连接并执行简单查询")
    void should_connectSuccessfully_when_datasourceConfigured() throws SQLException {
        // Given
        assertNotNull(dataSource, "DataSource 未注入, 请检查 spring.datasource 配置");

        // When
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            System.out.printf("[DB] url=%s | product=%s %s | driver=%s%n",
                    metaData.getURL(),
                    metaData.getDatabaseProductName(),
                    metaData.getDatabaseProductVersion(),
                    metaData.getDriverName());

            // Then
            assertTrue(connection.isValid(5), "数据库连接不可用");
            assertFalse(connection.isClosed(), "数据库连接已关闭");
            assertEquals(1, jdbcTemplate.queryForObject("select 1", Integer.class));
        }
    }

    @Test
    @DisplayName("数据库连通性 - users 表存在且可读取列信息")
    void should_listUsersTableColumns_when_tableAccessible() throws SQLException {
        // When
        List<String> columns = listColumnNames();

        // Then
        System.out.println("[DB] users 表列信息: " + columns);
        assertFalse(columns.isEmpty(), "users 表不存在或不可访问");
    }

    @Test
    @DisplayName("查询用户 - users 表中能查询到 admin 用户信息")
    void should_returnAdminUser_when_queryByUsername() throws SQLException {
        // Given
        String usernameColumn = resolveUsernameColumn();
        System.out.println("[DB] 使用的用户名字段: " + usernameColumn);

        // When
        List<Map<String, Object>> users = jdbcTemplate.queryForList(
                "select * from " + USERS_TABLE + " where " + usernameColumn + " = ?", ADMIN_USERNAME);

        // Then
        users.forEach(user -> {
            Map<String, Object> masked = new LinkedHashMap<>(user);
            if (masked.containsKey("password_hash")) {
                masked.put("password_hash", "***");
            }
            System.out.println("[DB] admin 用户信息: " + masked);
        });
        assertFalse(users.isEmpty(), "users 表中未查询到 admin 用户");
        Object actualUsername = users.get(0).get(usernameColumn);
        assertEquals(ADMIN_USERNAME, String.valueOf(actualUsername).trim());
    }

    private List<String> listColumnNames() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            List<String> columns = new ArrayList<>();
            try (ResultSet rs = metaData.getColumns(connection.getCatalog(), null, USERS_TABLE, null)) {
                while (rs.next()) {
                    columns.add(rs.getString("COLUMN_NAME"));
                }
            }
            return columns;
        }
    }

    private String resolveUsernameColumn() throws SQLException {
        List<String> columns = listColumnNames();
        for (String candidate : USERNAME_CANDIDATES) {
            for (String column : columns) {
                if (column.equalsIgnoreCase(candidate)) {
                    return column;
                }
            }
        }
        throw new IllegalStateException("users 表中未找到用户名字段, 实际列: " + columns);
    }
}