package com.sslx.aqas;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class ValkeyConnectionTests {

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    @DisplayName("Valkey连通性 - 连接工厂可用")
    void should_haveConnectionFactory_when_redisConfigured() {
        // Given & Then
        assertNotNull(connectionFactory, "RedisConnectionFactory 未注入, 请检查 spring.data.redis 配置");
        System.out.println("[Valkey] ConnectionFactory 类型: " + connectionFactory.getClass().getSimpleName());
    }

    @Test
    @DisplayName("Valkey连通性 - 能获取有效连接并执行PING命令")
    void should_connectSuccessfully_when_connectionFactoryConfigured() {
        // Given
        assertNotNull(connectionFactory, "RedisConnectionFactory 未注入");

        // When
        try (RedisConnection connection = connectionFactory.getConnection()) {
            // 执行 PING 命令
            String pingResult = connection.ping();
            System.out.println("[Valkey] PING 响应: " + pingResult);

            // Then
            assertEquals("PONG", pingResult, "Valkey PING 命令响应异常");
            assertTrue(connection.isClosed() || connection.ping() != null, "Valkey 连接不可用");
        }
    }

    @Test
    @DisplayName("Valkey连通性 - 能执行基本的读写操作")
    void should_readAndWrite_when_connectionAvailable() {
        // Given
        assertNotNull(redisTemplate, "StringRedisTemplate 未注入");
        String testKey = "aqas:test:connectivity";
        String testValue = "test-value-" + System.currentTimeMillis();

        try {
            // When - 写入数据
            redisTemplate.opsForValue().set(testKey, testValue);
            System.out.println("[Valkey] 写入数据: " + testKey + " = " + testValue);

            // When - 读取数据
            String readValue = redisTemplate.opsForValue().get(testKey);
            System.out.println("[Valkey] 读取数据: " + testKey + " = " + readValue);

            // Then
            assertNotNull(readValue, "从 Valkey 读取的数据为 null");
            assertEquals(testValue, readValue, "Valkey 读写数据不一致");

        } finally {
            // Cleanup - 删除测试数据
            Boolean deleted = redisTemplate.delete(testKey);
            System.out.println("[Valkey] 清理测试数据: " + testKey + " -> " + (Objects.equals(deleted, true) ? "成功" : "失败"));
        }
    }

    @Test
    @DisplayName("Valkey连通性 - 能获取服务器信息")
    void should_getServerInfo_when_connected() {
        // Given
        assertNotNull(connectionFactory, "RedisConnectionFactory 未注入");

        // When
        try (RedisConnection connection = connectionFactory.getConnection()) {
            String serverInfo = connection.info("server").toString();
            System.out.println("[Valkey] 服务器信息:\n" + serverInfo);

            // Then
            assertNotNull(serverInfo, "无法获取 Valkey 服务器信息");
            assertTrue(serverInfo.contains("redis_version") || serverInfo.contains("valkey_version"), 
                    "服务器信息中未找到版本标识");
        }
    }
}
