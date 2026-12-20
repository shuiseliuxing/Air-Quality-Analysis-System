package com.sslx.aqas.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sslx.aqas.vo.WeatherDataVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/** 室外实时天气按用户缓存：命中直接用，未命中调和风 API 并缓存 30 分钟；Valkey 不可用或缓存损坏时降级回源。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherCacheService {

    private static final String KEY_PREFIX = "aqas:weather:";
    private static final Duration TTL = Duration.ofMinutes(30);

    private final StringRedisTemplate redisTemplate;
    private final QWeatherService qWeatherService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WeatherDataVO getWeather(Long userId, String city) {
        if (city == null || city.isBlank()) {
            return null;
        }
        String normalized = normalize(city);
        String key = KEY_PREFIX + userId + ":" + normalized;

        WeatherDataVO cached = readCache(key);
        if (cached != null) {
            return cached;
        }
        WeatherDataVO vo = fetch(normalized);
        // 只缓存非 null 的真实数据，调用方的参考值回退永不入缓存
        if (vo != null) {
            writeCache(key, vo);
        }
        return vo;
    }

    // 复合串 "名|坐标" 取可读名；纯名/纯坐标原样返回。供 prompt/报告/显示复用
    public static String displayName(String city) {
        if (city == null) {
            return null;
        }
        int pipe = city.indexOf('|');
        return pipe >= 0 ? city.substring(0, pipe) : city;
    }

    // 坐标归一化到 2 位小数（与和风 API 精度一致），避免 GPS 抖动造成无谓 miss
    private String normalize(String city) {
        String trimmed = city.trim();
        // 必须先拆 "名|" 前缀再判坐标，否则 parseDouble("北京|39.92") 会抛错
        int pipe = trimmed.indexOf('|');
        String prefix = pipe >= 0 ? trimmed.substring(0, pipe + 1) : "";
        String loc = pipe >= 0 ? trimmed.substring(pipe + 1) : trimmed;
        if (loc.contains(",")) {
            String[] parts = loc.split(",");
            if (parts.length == 2) {
                try {
                    double lat = Double.parseDouble(parts[0].trim());
                    double lon = Double.parseDouble(parts[1].trim());
                    return prefix + String.format("%.2f,%.2f", lat, lon);
                } catch (NumberFormatException ignored) {
                    // 含逗号但非合法坐标，按城市名原样处理
                }
            }
        }
        return trimmed;
    }

    // city 可能是 "名|纬度,经度"（自动定位）、纯坐标串或城市名；坐标段走精确坐标查询
    private WeatherDataVO fetch(String city) {
        int pipe = city.indexOf('|');
        String name = pipe >= 0 ? city.substring(0, pipe) : null;
        String loc = pipe >= 0 ? city.substring(pipe + 1) : city;
        try {
            WeatherDataVO vo;
            String[] parts = loc.contains(",") ? loc.split(",") : null;
            if (parts != null && parts.length == 2) {
                vo = qWeatherService.getWeatherDataByCoordinates(Double.parseDouble(parts[1]), Double.parseDouble(parts[0]));
            } else {
                vo = qWeatherService.getWeatherData(loc);
            }
            // 坐标查询默认把 VO.city 设成坐标串，有名字时还原成可读城市名
            if (vo != null && name != null && !name.isEmpty()) {
                vo.setCity(name);
            }
            return vo;
        } catch (Exception e) {
            log.warn("获取空气质量数据失败: {}", e.getMessage());
            return null;
        }
    }

    private WeatherDataVO readCache(String key) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null || json.isEmpty()) {
                return null;
            }
            return objectMapper.readValue(json, WeatherDataVO.class);
        } catch (Exception e) {
            log.warn("读取天气缓存失败，回源 API: key={}, {}", key, e.getMessage());
            return null;
        }
    }

    private void writeCache(String key, WeatherDataVO vo) {
        try {
            String json = objectMapper.writeValueAsString(vo);
            redisTemplate.opsForValue().set(key, json, TTL);
        } catch (Exception e) {
            log.warn("写入天气缓存失败（不影响本次结果）: key={}, {}", key, e.getMessage());
        }
    }
}