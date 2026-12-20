package com.sslx.aqas.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.sslx.aqas.entity.SystemConfig;
import com.sslx.aqas.mapper.SystemConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * system_config 统一读取入口。分析是低频操作，不做缓存，保证管理端改配置立即生效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemConfigService {

    private final SystemConfigMapper systemConfigMapper;

    public String getString(String key, String defaultValue) {
        SystemConfig config = systemConfigMapper.selectOne(
                new QueryWrapper<SystemConfig>().eq("config_key", key));
        if (config == null || config.getConfigValue() == null) {
            return defaultValue;
        }
        return config.getConfigValue();
    }

    public int getInt(String key, int defaultValue) {
        String value = getString(key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            log.warn("系统配置 {} 的值 '{}' 不是有效整数，使用默认值 {}", key, value, defaultValue);
            return defaultValue;
        }
    }

    public double getDouble(String key, double defaultValue) {
        String value = getString(key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            log.warn("系统配置 {} 的值 '{}' 不是有效数字，使用默认值 {}", key, value, defaultValue);
            return defaultValue;
        }
    }
}
