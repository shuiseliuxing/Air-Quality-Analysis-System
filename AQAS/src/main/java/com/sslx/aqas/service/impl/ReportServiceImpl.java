package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.entity.AirQualityData;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.entity.WarningReport;
import com.sslx.aqas.mapper.AirQualityDataMapper;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.mapper.WarningReportMapper;
import com.sslx.aqas.security.AuthUserDetails;
import com.sslx.aqas.service.AiQuotaService;
import com.sslx.aqas.service.AnalysisPreprocessor;
import com.sslx.aqas.service.DeepSeekService;
import com.sslx.aqas.service.ReportService;
import com.sslx.aqas.service.SystemConfigService;
import com.sslx.aqas.service.UserMemoryService;
import com.sslx.aqas.service.WeatherCacheService;
import com.sslx.aqas.vo.WeatherDataVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 融合预警报告：综合用户当日产生的监测数据 + 室外实时天气 + 用户记忆，由 AI 生成 markdown 报告。
 * 三种触发：手动（10 分钟限流）、当日登录（每日一次）、在线定时（调度器判定）。
 * 三触发均先过生成资格守卫（城市非空 OR 当日有监测数据），登录/定时另需 report_subscription=true；
 * 守卫一律在限流键/日键/配额 increment 之前，避免不合资格用户白扣配额、白占日键、留 failed 行。
 * 配额双闸：report.daily.limit 独立上限 + ai.daily.limit 共享总闸，均在插入报告行之前检查——
 * 手动拒绝返回 429，登录/定时拒绝静默跳过，避免每小时刷失败行。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    private static final String MANUAL_KEY_PREFIX = "aqas:report:manual:";
    private static final String LOGIN_KEY_PREFIX = "aqas:report:login:";
    private static final DateTimeFormatter TITLE_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final String ELIGIBILITY_HINT =
            "尚未设置城市且今日无监测数据，暂无法生成报告：请先设置城市，或上传今日监测数据后重试";

    private static final String REPORT_SYSTEM_PROMPT = """
            你是空气质量融合预警分析师。请综合用户当日监测数据、室外实时天气与用户记忆，撰写一份融合预警报告。
            要求：
            - 使用 Markdown，依次输出五个章节：## 一、今日数据概览；## 二、超标风险与等级；## 三、室内外融合研判；## 四、个性化健康建议；## 五、行动清单。
            - 风险判定对照 GB 3095-2012 二级（24h，O3 为 8h）与 GB/T 18883-2022，引用统计数据中的最大值与超标率，明确给出风险等级（低/中/高/极高）。
            - 融合研判要结合室外天气对室内的影响（通风时机、污染输入、温湿度与甲醛/臭氧生成等），不能只罗列数据。
            - 个性化建议必须结合用户记忆中的敏感人群、健康关注点、房间面积、通风与环境类型。
            - 【室内数据】块是用户当日产生的监测数据；当日无数据时块内会注明"暂无室内监测数据"，此时在概览中明示"今日暂无室内上传数据"，仅基于室外数据与用户记忆给出建议，严禁编造室内数据。
            - 所有数值必须来自提供的数据，严禁虚构；室外数据缺失时如实说明。
            - 行动清单给出 3-5 条今日可执行的具体动作。
            """;

    private final WarningReportMapper reportMapper;
    private final UserMapper userMapper;
    private final AirQualityDataMapper airQualityDataMapper;
    private final AnalysisPreprocessor preprocessor;
    private final WeatherCacheService weatherCacheService;
    private final UserMemoryService userMemoryService;
    private final DeepSeekService deepSeekService;
    private final AiQuotaService aiQuotaService;
    private final StringRedisTemplate redisTemplate;
    private final ThreadPoolTaskExecutor reportExecutor;
    private final SystemConfigService configService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public Result<?> generateManual(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND, "用户不存在");
        }
        // 手动是主动行为：只校验资格，不校验订阅；守卫在限流键之前，不合资格点击不占 10 分钟锁
        if (!isEligible(user)) {
            return Result.fail(ResultCode.BAD_REQUEST, ELIGIBILITY_HINT);
        }
        String manualKey = MANUAL_KEY_PREFIX + userId;
        boolean limited = false;
        try {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(manualKey, "1", Duration.ofMinutes(10));
            limited = Boolean.FALSE.equals(ok);
        } catch (Exception e) {
            // fail-open：限流组件故障不阻断手动生成
            log.warn("报告限流检查失败，放行: userId={}, {}", userId, e.getMessage());
        }
        if (limited) {
            return Result.fail(ResultCode.TOO_MANY_REQUESTS, "报告生成限流：10 分钟一次，请稍后再试");
        }

        String quotaError = acquireDualQuota(userId);
        if (quotaError != null) {
            // 配额拒绝时释放限流键，避免用户被白锁 10 分钟
            try {
                redisTemplate.delete(manualKey);
            } catch (Exception ignored) {
            }
            return Result.fail(ResultCode.TOO_MANY_REQUESTS, quotaError);
        }

        Long reportId = insertGenerating(userId, "manual");
        try {
            reportExecutor.execute(() -> executeGeneration(userId, reportId));
        } catch (Exception e) {
            log.warn("报告任务提交失败: reportId={}, {}", reportId, e.getMessage());
            markFailed(reportId, "系统繁忙，报告任务提交失败，请稍后重试");
        }
        return Result.success(Map.of("id", reportId));
    }

    @Override
    public void onLogin(Long userId) {
        try {
            reportExecutor.execute(() -> {
                try {
                    User user = userMapper.selectById(userId);
                    if (user == null || !Boolean.TRUE.equals(user.getReportSubscription())) {
                        return;
                    }
                    // 守卫在日键之前：不合资格不占日键，当天晚些设置城市后重新登录仍可触发
                    if (!isEligible(user)) {
                        return;
                    }
                    // 每日一次：fail-closed，Valkey 异常时跳过，防止重复日报
                    String key = LOGIN_KEY_PREFIX + userId + ":" + LocalDate.now();
                    Boolean ok = redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofHours(25));
                    if (!Boolean.TRUE.equals(ok)) {
                        return;
                    }
                    if (!passQuota(userId)) {
                        return;
                    }
                    Long reportId = insertGenerating(userId, "login");
                    executeGeneration(userId, reportId);
                } catch (Exception e) {
                    log.warn("登录报告任务异常（不影响登录）: userId={}, {}", userId, e.getMessage());
                }
            });
        } catch (Exception e) {
            log.warn("登录报告提交失败（不影响登录）: userId={}, {}", userId, e.getMessage());
        }
    }

    @Override
    public void generateAuto(Long userId) {
        try {
            reportExecutor.execute(() -> {
                try {
                    // 调度器已预过滤订阅，这里再校验兜底（同时覆盖资格变化）
                    User user = userMapper.selectById(userId);
                    if (user == null || !Boolean.TRUE.equals(user.getReportSubscription()) || !isEligible(user)) {
                        return;
                    }
                    if (!passQuota(userId)) {
                        return;
                    }
                    Long reportId = insertGenerating(userId, "auto");
                    executeGeneration(userId, reportId);
                } catch (Exception e) {
                    log.warn("自动报告任务异常: userId={}, {}", userId, e.getMessage());
                }
            });
        } catch (Exception e) {
            log.warn("自动报告提交失败: userId={}, {}", userId, e.getMessage());
        }
    }

    private boolean passQuota(Long userId) {
        return acquireDualQuota(userId) == null;
    }

    private String acquireDualQuota(Long userId) {
        String reportError = aiQuotaService.tryAcquireReport(userId);
        if (reportError != null) {
            return reportError;
        }
        String aiError = aiQuotaService.tryAcquire(userId);
        if (aiError != null) {
            aiQuotaService.releaseReport(userId);
            return aiError;
        }
        return null;
    }

    /** 生成资格：城市非空 OR 当日有监测数据；口径与 generateContent 当日查询一致，不过滤 locationType */
    private boolean isEligible(User user) {
        return hasCity(user) || hasTodayData(user.getId());
    }

    private boolean hasCity(User user) {
        return user.getCity() != null && !user.getCity().isBlank();
    }

    private boolean hasTodayData(Long userId) {
        Long count = airQualityDataMapper.selectCount(new LambdaQueryWrapper<AirQualityData>()
                .eq(AirQualityData::getUserId, userId)
                .ge(AirQualityData::getCreatedAt, LocalDate.now().atStartOfDay()));
        return count != null && count > 0;
    }

    /** 开启订阅即触发首份报告：生成中/一小时内已有完成报告则跳过；共享登录日键防当日重新登录重复；同步插行+异步生成 */
    private Long triggerSubscribeReport(Long userId) {
        try {
            Long generating = reportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                    .eq(WarningReport::getUserId, userId).eq(WarningReport::getStatus, "generating"));
            if (generating != null && generating > 0) {
                return null;
            }
            int intervalMinutes = configService.getInt("report.auto-interval-minutes", 60);
            WarningReport latestDone = reportMapper.selectOne(new LambdaQueryWrapper<WarningReport>()
                    .eq(WarningReport::getUserId, userId).eq(WarningReport::getStatus, "done")
                    .orderByDesc(WarningReport::getCreatedAt).last("LIMIT 1"));
            if (latestDone != null
                    && latestDone.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(intervalMinutes))) {
                return null;
            }
            // 与 onLogin 共享日键：订阅首报占用当日名额，重新登录不再重复生成
            String key = LOGIN_KEY_PREFIX + userId + ":" + LocalDate.now();
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofHours(25));
            if (!Boolean.TRUE.equals(ok)) {
                return null;
            }
            if (!passQuota(userId)) {
                return null;
            }
            Long reportId = insertGenerating(userId, "subscribe");
            try {
                reportExecutor.execute(() -> executeGeneration(userId, reportId));
            } catch (Exception e) {
                markFailed(reportId, "系统繁忙，报告任务提交失败，请稍后重试");
            }
            return reportId;
        } catch (Exception e) {
            log.warn("订阅首份报告触发失败（不影响订阅）: userId={}, {}", userId, e.getMessage());
            return null;
        }
    }

    private Long insertGenerating(Long userId, String source) {
        WarningReport row = new WarningReport();
        row.setUserId(userId);
        row.setTriggerSource(source);
        row.setStatus("generating");
        row.setTitle(buildTitle(source));
        row.setIsRead(false);
        row.setCreatedAt(LocalDateTime.now());
        reportMapper.insert(row);
        return row.getId();
    }

    private String buildTitle(String source) {
        String label = switch (source) {
            case "manual" -> "手动";
            case "login" -> "登录";
            case "subscribe" -> "订阅";
            default -> "定时";
        };
        return "融合预警报告 " + TITLE_FMT.format(LocalDateTime.now()) + "（" + label + "）";
    }

    private void executeGeneration(Long userId, Long reportId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            markFailed(reportId, "用户不存在");
            return;
        }
        // 登录/调度线程没有 SecurityContext，executor decorator 传播的是空上下文；
        // 显式设置才能让 StatsLogService 把 ai_call_log 归属到该用户
        setupSecurityContext(user);
        try {
            generateContent(userId, user, reportId);
        } catch (Exception e) {
            log.warn("融合报告生成失败: reportId={}, {}", reportId, e.getMessage());
            markFailed(reportId, e.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void setupSecurityContext(User user) {
        List<SimpleGrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_" + user.getRole().toUpperCase()));
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(user.getUsername(), null, authorities);
        authentication.setDetails(new AuthUserDetails(user.getId(), user.getUsername(), user.getRole()));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    /** 室外数据首次为空（多为瞬时连接超时）时稍候重试一次；报告异步生成，重试不阻塞用户 */
    private WeatherDataVO fetchWeatherForReport(Long userId, String city) {
        WeatherDataVO weather = weatherCacheService.getWeather(userId, city);
        if (weather == null) {
            log.info("室外数据首次获取为空，重试一次: userId={}, city={}", userId, WeatherCacheService.displayName(city));
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            weather = weatherCacheService.getWeather(userId, city);
        }
        return weather;
    }

    private void generateContent(Long userId, User user, Long reportId) throws Exception {
        // 当日产生的全部监测数据（上传/对话录入），不按 locationType 过滤
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<AirQualityData> rows = airQualityDataMapper.selectList(new LambdaQueryWrapper<AirQualityData>()
                .eq(AirQualityData::getUserId, userId)
                .ge(AirQualityData::getCreatedAt, todayStart));
        AnalysisPreprocessor.PreprocessResult pre = preprocessor.preprocess(rows);

        WeatherDataVO weather = null;
        if (user.getCity() != null && !user.getCity().isBlank()) {
            weather = fetchWeatherForReport(userId, user.getCity());
        }

        String prompt = buildReportPrompt(weather, pre, userId);
        log.info("融合报告生成: reportId={}, 当日数据行数={}, prompt长度={}", reportId, pre.rowCount(), prompt.length());
        List<DeepSeekService.ChatMessage> messages = List.of(
                new DeepSeekService.ChatMessage("system", REPORT_SYSTEM_PROMPT),
                new DeepSeekService.ChatMessage("user", prompt));
        DeepSeekService.ChatResponse response = deepSeekService.chat(messages);
        String content = response.getContent();
        if (content == null || content.isBlank()) {
            markFailed(reportId, "AI 返回空内容，请稍后重试");
            return;
        }
        reportMapper.update(null, new LambdaUpdateWrapper<WarningReport>()
                .set(WarningReport::getContent, content)
                .set(WarningReport::getTokensConsumed, response.getTotalTokens())
                .set(WarningReport::getStatus, "done")
                .eq(WarningReport::getId, reportId));
    }

    private String buildReportPrompt(WeatherDataVO weather, AnalysisPreprocessor.PreprocessResult pre,
                                     Long userId) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("请生成今日空气质量融合预警报告。\n\n");
        sb.append("【室外数据】\n");
        if (weather != null) {
            sb.append(String.format("- 城市: %s%n", weather.getCity()));
            sb.append(String.format("- AQI: %s (%s)%n", weather.getAqi(), weather.getDescription()));
            sb.append(String.format("- PM2.5: %s μg/m³, PM10: %s μg/m³%n", weather.getPm25(), weather.getPm10()));
            sb.append(String.format("- 温度: %s℃, 湿度: %s%%, 风速: %s m/s%n",
                    weather.getTemperature(), weather.getHumidity(), weather.getWindSpeed()));
        } else {
            sb.append("暂不可用（用户未设置城市或天气服务异常）。请仅基于室内数据与用户记忆分析，并在报告中说明室外数据缺失。\n");
        }
        sb.append("\n").append(pre.dataBlock()).append("\n\n");
        sb.append("【统计与限值对照】\n");
        sb.append(objectMapper.writeValueAsString(pre.statsData())).append("\n\n");
        sb.append(userMemoryService.buildMemoryPromptBlock(userId));
        sb.append("\n请严格按系统提示的五段结构输出报告。");
        return sb.toString();
    }

    private void markFailed(Long reportId, String message) {
        try {
            String msg = message == null || message.isBlank() ? "未知错误" : message;
            if (msg.length() > 500) {
                msg = msg.substring(0, 500);
            }
            reportMapper.update(null, new LambdaUpdateWrapper<WarningReport>()
                    .set(WarningReport::getStatus, "failed")
                    .set(WarningReport::getErrorMessage, msg)
                    .eq(WarningReport::getId, reportId));
        } catch (Exception e) {
            log.warn("报告失败状态落库失败: reportId={}, {}", reportId, e.getMessage());
        }
    }

    @Override
    public Result<?> listReports(Long userId, int page, int size) {
        Page<WarningReport> result = reportMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<WarningReport>()
                        .eq(WarningReport::getUserId, userId)
                        .orderByDesc(WarningReport::getCreatedAt));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", result.getRecords());
        data.put("total", result.getTotal());
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    @Override
    public Result<?> getReport(Long userId, Long id) {
        WarningReport report = reportMapper.selectById(id);
        if (report == null || !report.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "报告不存在");
        }
        return Result.success(report);
    }

    @Override
    public Result<?> unreadCount(Long userId) {
        Long count = reportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getUserId, userId)
                .eq(WarningReport::getStatus, "done")
                .eq(WarningReport::getIsRead, false));
        return Result.success(Map.of("count", count));
    }

    @Override
    public Result<?> markRead(Long userId, Long id) {
        WarningReport report = reportMapper.selectById(id);
        if (report == null || !report.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "报告不存在");
        }
        if (Boolean.FALSE.equals(report.getIsRead())) {
            reportMapper.update(null, new LambdaUpdateWrapper<WarningReport>()
                    .set(WarningReport::getIsRead, true)
                    .eq(WarningReport::getId, id));
        }
        return Result.success("已标记为已读");
    }

    @Override
    public Result<?> markAllRead(Long userId) {
        // 只标记 done：generating 行完成后仍应计入未读
        reportMapper.update(null, new LambdaUpdateWrapper<WarningReport>()
                .set(WarningReport::getIsRead, true)
                .eq(WarningReport::getUserId, userId)
                .eq(WarningReport::getStatus, "done")
                .eq(WarningReport::getIsRead, false));
        return Result.success("全部已读");
    }

    @Override
    public Result<?> deleteReport(Long userId, Long id) {
        WarningReport report = reportMapper.selectById(id);
        if (report == null || !report.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "报告不存在");
        }
        reportMapper.deleteById(id);
        return Result.success("删除成功");
    }

    @Override
    public Result<?> deleteReportsBatch(Long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "请选择要删除的报告");
        }
        int deleted = reportMapper.delete(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getUserId, userId)
                .in(WarningReport::getId, ids));
        return Result.success("删除成功", deleted);
    }

    @Override
    public Result<?> getSubscription(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND, "用户不存在");
        }
        boolean citySet = hasCity(user);
        boolean todayData = hasTodayData(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("subscribed", Boolean.TRUE.equals(user.getReportSubscription()));
        data.put("eligible", citySet || todayData);
        data.put("citySet", citySet);
        data.put("hasTodayData", todayData);
        // 随响应带回城市串供 CityDialog 回显，前端省一次 getUserCity 请求
        data.put("city", user.getCity() == null ? "" : user.getCity());
        return Result.success(data);
    }

    @Override
    public Result<?> updateSubscription(Long userId, boolean subscribed) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND, "用户不存在");
        }
        if (subscribed && !isEligible(user)) {
            return Result.fail(ResultCode.BAD_REQUEST, ELIGIBILITY_HINT);
        }
        boolean wasSubscribed = Boolean.TRUE.equals(user.getReportSubscription());
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .set(User::getReportSubscription, subscribed)
                .eq(User::getId, userId));
        // 仅 OFF→ON 跃迁触发首份报告；同步插行保证返回时 generating 行已存在，前端刷新即可见
        boolean triggered = false;
        if (subscribed && !wasSubscribed) {
            triggered = triggerSubscribeReport(userId) != null;
        }
        return Result.success(subscribed ? "已开启报告订阅" : "已关闭报告订阅", Map.of("triggered", triggered));
    }
}