package com.sslx.aqas.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * AI 调用每日配额：按用户操作计次（一条对话/一次分析各计 1，系统子调用不计）。
 * 计数存 Valkey，键按自然日隔离；Valkey 不可用时放行，绝不因配额组件故障阻断对话。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiQuotaService {

    private static final String KEY_PREFIX = "aqas:ai-quota:";
    private static final String REPORT_KEY_PREFIX = "aqas:report-quota:";
    private static final String CONFIG_KEY = "ai.daily.limit";
    private static final int DEFAULT_LIMIT = 50;
    private static final String TTL_SECONDS = String.valueOf(Duration.ofHours(25).toSeconds());

    private static final DefaultRedisScript<Long> INCR_WITH_EXPIRE_SCRIPT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) " +
            "if c == 1 or redis.call('TTL', KEYS[1]) == -1 then " +
            "  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])) " +
            "end " +
            "return c",
            Long.class);

    private static final DefaultRedisScript<Long> SAFE_DECR_SCRIPT = new DefaultRedisScript<>(
            "local c = tonumber(redis.call('GET', KEYS[1]) or '0') " +
            "if c > 0 then return redis.call('DECR', KEYS[1]) end " +
            "return 0",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final SystemConfigService configService;

    /** 返回 null 表示放行；否则返回拒绝文案。限额 ≤0 视为不限。 */
    public String tryAcquire(Long userId) {
        return tryAcquire(userId, KEY_PREFIX, CONFIG_KEY, DEFAULT_LIMIT, "今日AI调用次数已达上限（%d次），请明天再试");
    }

    /** 融合报告独立配额，与 AI 总闸同范式；两者都通过才允许生成报告。 */
    public String tryAcquireReport(Long userId) {
        return tryAcquire(userId, REPORT_KEY_PREFIX, "report.daily.limit", 10, "今日融合报告份数已达上限（%d份），请明天再试");
    }

    /** 双闸校验中 AI 总配额拒绝时回滚刚刚扣减的报告独立配额，避免白耗次数。 */
    public void releaseReport(Long userId) {
        int limit = configService.getInt("report.daily.limit", 10);
        if (limit <= 0) {
            return;
        }
        String key = REPORT_KEY_PREFIX + userId + ":" + LocalDate.now();
        try {
            redisTemplate.execute(SAFE_DECR_SCRIPT, List.of(key));
        } catch (Exception e) {
            log.warn("回滚报告配额失败: userId={}, {}", userId, e.getMessage());
        }
    }

    private String tryAcquire(Long userId, String keyPrefix, String configKey, int defaultLimit, String rejectFormat) {
        int limit = configService.getInt(configKey, defaultLimit);
        if (limit <= 0) {
            return null;
        }
        String key = keyPrefix + userId + ":" + LocalDate.now();
        try {
            Long count = redisTemplate.execute(INCR_WITH_EXPIRE_SCRIPT, List.of(key), TTL_SECONDS);
            if (count != null && count > limit) {
                return String.format(rejectFormat, limit);
            }
            return null;
        } catch (Exception e) {
            log.warn("配额检查失败，放行本次请求: userId={}, keyPrefix={}, {}", userId, keyPrefix, e.getMessage());
            return null;
        }
    }
}