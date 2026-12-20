package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sslx.aqas.common.ChatValidationException;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.common.StreamCancelledException;
import com.sslx.aqas.config.DeepSeekConfig;
import com.sslx.aqas.dto.AnalysisRequest;
import com.sslx.aqas.entity.AirQualityData;
import com.sslx.aqas.entity.AnalysisRecord;
import com.sslx.aqas.entity.FileUpload;
import com.sslx.aqas.mapper.AirQualityDataMapper;
import com.sslx.aqas.mapper.AnalysisRecordMapper;
import com.sslx.aqas.mapper.FileUploadMapper;
import com.sslx.aqas.service.AiQuotaService;
import com.sslx.aqas.service.AnalysisPreprocessor;
import com.sslx.aqas.service.AnalysisService;
import com.sslx.aqas.service.DeepSeekService;
import com.sslx.aqas.service.SystemConfigService;
import com.sslx.aqas.service.UserMemoryService;
import com.sslx.aqas.service.WeatherCacheService;
import com.sslx.aqas.vo.AnalysisRecordVO;
import com.sslx.aqas.vo.WeatherDataVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnalysisServiceImpl implements AnalysisService {

    private static final long SSE_TIMEOUT_MS = 5 * 60 * 1000L;
    private static final int DATA_QUERY_BATCH_SIZE = 1000;
    private static final int MAX_DETAIL_DATA_ROWS = 500;
    private static final int[] IAQI_LEVELS = {0, 50, 100, 150, 200, 300, 400, 500};
    // HJ 633-2012 24 小时平均浓度限值（O3 为 8 小时平均，>800 段沿用 1 小时上限截断）
    private static final double[] BP_PM25 = {0, 35, 75, 115, 150, 250, 350, 500};
    private static final double[] BP_PM10 = {0, 50, 150, 250, 350, 420, 500, 600};
    private static final double[] BP_SO2 = {0, 50, 150, 475, 800, 1600, 2100, 2620};
    private static final double[] BP_NO2 = {0, 40, 80, 180, 280, 565, 750, 940};
    private static final double[] BP_CO = {0, 2, 4, 14, 24, 36, 48, 60};
    private static final double[] BP_O3 = {0, 100, 160, 215, 265, 800, 1000, 1200};
    private static final String ANALYST_SYSTEM_PROMPT =
            "你是专业的空气质量分析师，请根据提供的数据生成详细的分析报告。使用Markdown格式，结构清晰，建议具体可操作。";

    private final AnalysisRecordMapper analysisRecordMapper;
    private final AirQualityDataMapper airQualityDataMapper;
    private final FileUploadMapper fileUploadMapper;
    private final DeepSeekService deepSeekService;
    private final DeepSeekConfig deepSeekConfig;
    private final WeatherCacheService weatherCacheService;
    private final UserMemoryService userMemoryService;
    private final AnalysisPreprocessor preprocessor;
    private final SystemConfigService configService;
    private final AiQuotaService aiQuotaService;
    private final ThreadPoolTaskExecutor analysisStreamExecutor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 一次分析的数据加载结果，同步与流式共用 */
    private record AnalysisContext(WeatherDataVO weather, List<AirQualityData> indoorDataList,
                                   int indoorAqi, int outdoorAqi, int overallAqi, String riskLevel) {}

    @Override
    public Result<?> analyze(Long userId, AnalysisRequest request) {
        long startTime = System.currentTimeMillis();
        String limitError = rowLimitError(userId, request);
        if (limitError != null) {
            return Result.fail(ResultCode.BAD_REQUEST, limitError);
        }
        String quotaError = aiQuotaService.tryAcquire(userId);
        if (quotaError != null) {
            return Result.fail(ResultCode.TOO_MANY_REQUESTS, quotaError);
        }
        AnalysisContext ctx = loadContext(userId, request);
        AnalysisPreprocessor.PreprocessResult pre = preprocessor.preprocess(ctx.indoorDataList());

        String analysis;
        List<String> suggestions;
        String feedback;
        int tokensConsumed = 0;
        boolean degraded = false;

        try {
            String prompt = buildAnalysisPrompt(ctx, pre.dataBlock(), request.getUserNote(), userId);
            log.info("同步分析 prompt 模式={}, 数据行数={}, prompt长度={}",
                    pre.rawMode() ? "raw" : "preprocessed", pre.rowCount(), prompt.length());
            List<DeepSeekService.ChatMessage> messages = new ArrayList<>();
            messages.add(new DeepSeekService.ChatMessage("system", ANALYST_SYSTEM_PROMPT));
            messages.add(new DeepSeekService.ChatMessage("user", prompt));

            DeepSeekService.ChatResponse response = deepSeekService.chat(messages);
            analysis = response.getContent();
            tokensConsumed = response.getTotalTokens();
            if (analysis == null || analysis.isBlank()) {
                log.warn("DeepSeek 分析返回空内容，使用降级方案");
                analysis = generateFallbackAnalysis(ctx);
                degraded = true;
            }

            suggestions = generateAISuggestions(ctx);
            feedback = generateDataFeedback(ctx.indoorDataList());
        } catch (Exception e) {
            log.error("DeepSeek 分析失败，使用降级方案", e);
            analysis = generateFallbackAnalysis(ctx);
            suggestions = generateFallbackSuggestions(ctx);
            feedback = generateDataFeedback(ctx.indoorDataList());
            degraded = true;
        }

        AnalysisRecord record = persistRecord(userId, request, ctx, analysis, suggestions, feedback,
                tokensConsumed, startTime, pre);

        if (!degraded) {
            userMemoryService.extractAndMergeAsync(userId, memorySnippet(request.getUserNote(), analysis));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recordId", record.getId());
        result.put("overallAqi", ctx.overallAqi());
        result.put("indoorAqi", ctx.indoorAqi());
        result.put("outdoorAqi", ctx.outdoorAqi());
        result.put("healthRiskLevel", ctx.riskLevel());
        result.put("analysis", analysis);
        result.put("suggestions", suggestions);
        result.put("dataFeedback", feedback);
        result.put("weather", ctx.weather());
        result.put("indoorData", ctx.indoorDataList());
        result.put("responseTimeMs", record.getResponseTimeMs());
        result.put("tokensConsumed", tokensConsumed);
        return Result.success(result);
    }

    @Override
    public SseEmitter analyzeStream(Long userId, AnalysisRequest request) {
        boolean noFiles = request.getFileIds() == null || request.getFileIds().length == 0;
        boolean noData = request.getDataIds() == null || request.getDataIds().length == 0;
        if (noFiles && noData) {
            // 复用聊天的校验异常类型：GlobalExceptionHandler 已把它转成 JSON-200，前端 SSE 客户端有对应分支
            throw new ChatValidationException(ResultCode.BAD_REQUEST, "请选择要分析的数据文件");
        }

        String limitError = rowLimitError(userId, request);
        if (limitError != null) {
            throw new ChatValidationException(ResultCode.BAD_REQUEST, limitError);
        }

        String quotaError = aiQuotaService.tryAcquire(userId);
        if (quotaError != null) {
            throw new ChatValidationException(ResultCode.TOO_MANY_REQUESTS, quotaError);
        }

        // 容器默认异步超时只有 30 秒，流式分析必须显式指定超时
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        emitter.onTimeout(() -> {
            cancelled.set(true);
            emitter.complete();
        });
        emitter.onError(e -> cancelled.set(true));
        emitter.onCompletion(() -> cancelled.set(true));

        try {
            analysisStreamExecutor.execute(() -> runAnalysisStream(userId, request, emitter, cancelled));
        } catch (TaskRejectedException e) {
            throw new ChatValidationException(ResultCode.SERVICE_UNAVAILABLE, "分析服务繁忙，请稍后再试");
        }
        return emitter;
    }

    /**
     * 运行在 analysis-stream-* 线程上，userId 已在请求线程取出（SecurityContext 不会跨线程传播）
     */
    private void runAnalysisStream(Long userId, AnalysisRequest request,
                                   SseEmitter emitter, AtomicBoolean cancelled) {
        long startTime = System.currentTimeMillis();
        StringBuilder reply = new StringBuilder();
        AnalysisContext ctx = null;
        AnalysisPreprocessor.PreprocessResult pre = null;
        boolean persisted = false;
        boolean degraded = false;
        try {
            // 先提交响应头，客户端不必等到数据加载完才拿到连接
            sendSse(emitter, "start", Map.of());

            ctx = loadContext(userId, request);
            pre = preprocessor.preprocess(ctx.indoorDataList());
            sendSse(emitter, "stage", Map.of(
                    "stage", "prompt",
                    "mode", pre.rawMode() ? "raw" : "preprocessed",
                    "rowCount", pre.rowCount()));

            String prompt = buildAnalysisPrompt(ctx, pre.dataBlock(), request.getUserNote(), userId);
            log.info("流式分析 prompt 模式={}, 数据行数={}, prompt长度={}",
                    pre.rawMode() ? "raw" : "preprocessed", pre.rowCount(), prompt.length());

            try {
                deepSeekService.chatStreamWithContext(ANALYST_SYSTEM_PROMPT, prompt, null, delta -> {
                    if (cancelled.get()) {
                        throw new StreamCancelledException();
                    }
                    reply.append(delta);
                    sendSse(emitter, "delta", Map.of("content", delta));
                });
                // 上游偶发返回 200 但不带任何 token，按失败降级
                if (reply.length() == 0) {
                    throw new IllegalStateException("DeepSeek 流式响应未返回任何内容");
                }
            } catch (StreamCancelledException e) {
                throw e;
            } catch (Exception e) {
                log.error("DeepSeek 流式分析失败", e);
                if (reply.length() > 0) {
                    persistRecord(userId, request, ctx, reply.toString(),
                            generateFallbackSuggestions(ctx), generateDataFeedback(ctx.indoorDataList()),
                            0, startTime, pre);
                    persisted = true;
                    sendSse(emitter, "error", Map.of("message", "AI 服务中断，已保存部分分析"));
                    return;
                }
                degraded = true;
                String fallback = generateFallbackAnalysis(ctx);
                reply.append(fallback);
                sendSse(emitter, "delta", Map.of("content", fallback));
            }

            sendSse(emitter, "stage", Map.of("stage", "suggestions"));
            List<String> suggestions = generateAISuggestions(ctx);
            String feedback = generateDataFeedback(ctx.indoorDataList());
            // chatStream 不解析 usage，流式记录的 tokens_consumed 恒为 0（已知局限）
            AnalysisRecord record = persistRecord(userId, request, ctx, reply.toString(),
                    suggestions, feedback, 0, startTime, pre);
            persisted = true;

            if (!degraded) {
                userMemoryService.extractAndMergeAsync(userId, memorySnippet(request.getUserNote(), reply.toString()));
            }

            Map<String, Object> done = new LinkedHashMap<>();
            done.put("recordId", record.getId());
            done.put("overallAqi", ctx.overallAqi());
            done.put("indoorAqi", ctx.indoorAqi());
            done.put("outdoorAqi", ctx.outdoorAqi());
            done.put("healthRiskLevel", ctx.riskLevel());
            done.put("suggestions", suggestions);
            done.put("weather", ctx.weather());
            done.put("responseTimeMs", record.getResponseTimeMs());
            sendSse(emitter, "done", Map.of("record", done));
        } catch (StreamCancelledException e) {
            log.info("客户端已断开，终止流式分析");
            if (!persisted && reply.length() > 0 && ctx != null) {
                persistRecord(userId, request, ctx, reply.toString(),
                        generateFallbackSuggestions(ctx), generateDataFeedback(ctx.indoorDataList()),
                        0, startTime, pre);
            }
        } catch (Exception e) {
            log.error("流式分析处理失败", e);
            if (!cancelled.get()) {
                try {
                    sendSse(emitter, "error", Map.of("message", "分析失败，请稍后重试"));
                } catch (StreamCancelledException ignored) {
                    // 客户端已断开，无需再通知
                }
            }
        } finally {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // emitter 可能已因超时或断连完成
            }
        }
    }

    /** 合并总行数超限时返回友好提示，否则 null；用 COUNT 提前拒绝，避免先把海量行加载进内存 */
    private String rowLimitError(Long userId, AnalysisRequest request) {
        long total = 0;
        if (request.getFileIds() != null && request.getFileIds().length > 0) {
            total += airQualityDataMapper.selectCount(new LambdaQueryWrapper<AirQualityData>()
                    .in(AirQualityData::getFileId, Arrays.asList(request.getFileIds()))
                    .eq(AirQualityData::getUserId, userId));
        }
        if (request.getDataIds() != null && request.getDataIds().length > 0) {
            total += airQualityDataMapper.selectCount(new LambdaQueryWrapper<AirQualityData>()
                    .in(AirQualityData::getId, Arrays.asList(request.getDataIds()))
                    .eq(AirQualityData::getUserId, userId));
        }
        int maxTotalRows = configService.getInt("analysis.max-total-rows", 50000);
        if (total > maxTotalRows) {
            return String.format("所选数据共 %d 行，超过单次分析上限 %d 行，请减少文件后重试", total, maxTotalRows);
        }
        return null;
    }

    private AnalysisContext loadContext(Long userId, AnalysisRequest request) {
        String city = request.getCity() != null ? request.getCity() : "北京";
        WeatherDataVO weather = weatherCacheService.getWeather(userId, city);
        if (weather == null) {
            log.warn("无法获取{}的室外实时数据，分析将使用参考值", city);
            weather = new WeatherDataVO(WeatherCacheService.displayName(city), 75, new BigDecimal("35.0"), new BigDecimal("55.0"),
                    new BigDecimal("20.0"), new BigDecimal("50.0"), new BigDecimal("2.0"), "数据暂缺，以下为参考值");
        }

        List<AirQualityData> indoorDataList = new ArrayList<>();
        if (request.getFileIds() != null && request.getFileIds().length > 0) {
            for (Long fileId : request.getFileIds()) {
                FileUpload file = fileUploadMapper.selectById(fileId);
                if (file == null || !file.getUserId().equals(userId)) continue;
                LambdaQueryWrapper<AirQualityData> wrapper = new LambdaQueryWrapper<>();
                wrapper.eq(AirQualityData::getFileId, fileId)
                       .eq(AirQualityData::getUserId, userId);
                indoorDataList.addAll(airQualityDataMapper.selectList(wrapper));
            }
        }

        if (request.getDataIds() != null && request.getDataIds().length > 0) {
            indoorDataList.addAll(loadAirQualityDataByIds(userId, request.getDataIds(), request.getDataIds().length));
        }

        int indoorAqi = calculateIndoorAqi(indoorDataList);
        int outdoorAqi = weather.getAqi() != null ? weather.getAqi() : 75;
        // 无室内数据时直接采用室外 AQI；两者兼具时取较大值，避免均值稀释严重单侧污染
        int overallAqi = indoorDataList.isEmpty() ? outdoorAqi : Math.max(indoorAqi, outdoorAqi);
        String riskLevel = assessRiskLevel(overallAqi, indoorDataList);
        return new AnalysisContext(weather, indoorDataList, indoorAqi, outdoorAqi, overallAqi, riskLevel);
    }

    private AnalysisRecord persistRecord(Long userId, AnalysisRequest request, AnalysisContext ctx,
                                         String analysis, List<String> suggestions, String feedback,
                                         int tokensConsumed, long startTime,
                                         AnalysisPreprocessor.PreprocessResult pre) {
        Long[] dataIds = ctx.indoorDataList().stream().map(AirQualityData::getId).toArray(Long[]::new);
        Long[] fileIds = request.getFileIds() != null ? request.getFileIds() : new Long[0];

        AnalysisRecord record = new AnalysisRecord();
        record.setUserId(userId);
        record.setDataIds(dataIds);
        record.setFileIds(fileIds);
        record.setSourceType(request.getSourceType() != null ? request.getSourceType() : (fileIds.length > 0 ? "file" : "chat"));
        record.setOverallAqi(ctx.overallAqi());
        record.setIndoorAqi(ctx.indoorAqi());
        record.setOutdoorAqi(ctx.outdoorAqi());
        record.setHealthRiskLevel(ctx.riskLevel());
        record.setAiAnalysis(analysis);
        try {
            record.setAiSuggestions(objectMapper.writeValueAsString(suggestions));
        } catch (Exception e) {
            record.setAiSuggestions("[]");
        }
        record.setDataFeedback(feedback);
        record.setModelUsed(deepSeekConfig.getModel());
        record.setTokensConsumed(tokensConsumed);
        record.setResponseTimeMs((int) (System.currentTimeMillis() - startTime));
        record.setCreatedAt(LocalDateTime.now());
        if (pre != null) {
            try {
                record.setStatsData(objectMapper.writeValueAsString(pre.statsData()));
            } catch (Exception e) {
                log.warn("序列化分析统计数据失败: {}", e.getMessage());
            }
        }
        try {
            record.setWeatherData(objectMapper.writeValueAsString(ctx.weather()));
        } catch (Exception e) {
            log.warn("序列化天气快照失败: {}", e.getMessage());
        }
        analysisRecordMapper.insert(record);
        return record;
    }

    private String buildAnalysisPrompt(AnalysisContext ctx, String dataBlock, String userNote, Long userId) {
        WeatherDataVO weather = ctx.weather();
        StringBuilder sb = new StringBuilder();
        sb.append("请根据以下数据生成空气质量综合分析报告：\n\n");
        sb.append("【室外数据】\n");
        sb.append(String.format("- 城市: %s\n", weather.getCity()));
        sb.append(String.format("- AQI: %d (%s)\n", weather.getAqi(), weather.getDescription()));
        sb.append(String.format("- PM2.5: %s μg/m³, PM10: %s μg/m³\n", weather.getPm25(), weather.getPm10()));
        sb.append(String.format("- 温度: %s℃, 湿度: %s%%, 风速: %s m/s\n\n", weather.getTemperature(), weather.getHumidity(), weather.getWindSpeed()));

        sb.append(dataBlock).append("\n\n");

        sb.append("【计算结果】\n");
        sb.append(String.format("- 室内AQI: %d\n", ctx.indoorAqi()));
        sb.append(String.format("- 室外AQI: %d\n", ctx.outdoorAqi()));
        sb.append(String.format("- 综合AQI: %d\n", ctx.overallAqi()));
        sb.append(String.format("- 健康风险等级: %s\n\n", ctx.riskLevel()));

        if (userNote != null && !userNote.isBlank()) {
            sb.append("【用户补充说明】\n");
            sb.append("以下是用户针对本次分析补充的背景与关注点，请结合数据予以参考，但仍按下方要求的报告结构输出：\n");
            sb.append(userNote.trim()).append("\n\n");
        }

        sb.append(userMemoryService.buildMemoryPromptBlock(userId));

        sb.append("请生成包含以下部分的报告：\n");
        sb.append("1. 总体评估（综合AQI、室内外对比、风险等级）\n");
        sb.append("2. 室内空气质量分析（如有数据）\n");
        sb.append("3. 室外空气质量分析\n");
        sb.append("4. 室内外对比及原因分析\n");
        sb.append("5. 具体改善建议（至少3条，可操作）\n");

        return sb.toString();
    }

    private String memorySnippet(String userNote, String report) {
        String head = report == null ? "" : (report.length() > 1000 ? report.substring(0, 1000) : report);
        return (userNote == null ? "" : userNote) + "\n" + head;
    }

    private List<String> generateAISuggestions(AnalysisContext ctx) {
        try {
            String prompt = String.format(
                    "基于以下情况给出3-5条简洁的改善建议（每条不超过30字）：\n" +
                    "- 室内AQI: %d, 室外AQI: %d\n" +
                    "- 室外PM2.5: %s μg/m³\n" +
                    "- 温度: %s℃, 湿度: %s%%\n" +
                    "直接返回JSON数组格式，如：[\"建议1\", \"建议2\"]",
                    ctx.indoorAqi(), ctx.outdoorAqi(), ctx.weather().getPm25(),
                    ctx.weather().getTemperature(), ctx.weather().getHumidity()
            );

            List<DeepSeekService.ChatMessage> messages = new ArrayList<>();
            messages.add(new DeepSeekService.ChatMessage("system", "你是空气质量改善顾问，给出简洁实用的建议。只返回JSON数组，不要其他内容。"));
            messages.add(new DeepSeekService.ChatMessage("user", prompt));

            DeepSeekService.ChatResponse response = deepSeekService.chat(messages);
            String content = response.getContent().trim();

            if (content.startsWith("[")) {
                return objectMapper.readValue(content, objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
            }
        } catch (Exception e) {
            log.warn("AI 建议生成失败", e);
        }

        return generateFallbackSuggestions(ctx);
    }

    @Override
    public Result<?> getRecordList(Long userId, Integer page, Integer size) {
        Page<AnalysisRecord> pageObj = new Page<>(page, size);
        LambdaQueryWrapper<AnalysisRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(AnalysisRecord::getUserId, userId)
               .orderByDesc(AnalysisRecord::getCreatedAt);
        Page<AnalysisRecord> result = analysisRecordMapper.selectPage(pageObj, wrapper);

        List<AnalysisRecordVO> voList = result.getRecords().stream().map(r -> {
            AnalysisRecordVO vo = new AnalysisRecordVO();
            vo.setId(r.getId());
            vo.setSourceType(r.getSourceType());
            vo.setOverallAqi(r.getOverallAqi());
            vo.setHealthRiskLevel(r.getHealthRiskLevel());
            vo.setAiAnalysis(r.getAiAnalysis());
            try {
                vo.setAiSuggestions(r.getAiSuggestions() != null ? objectMapper.readValue(r.getAiSuggestions(), List.class) : null);
            } catch (Exception e) {
                vo.setAiSuggestions(r.getAiSuggestions());
            }
            vo.setDataFeedback(r.getDataFeedback());
            vo.setModelUsed(r.getModelUsed());
            vo.setResponseTimeMs(r.getResponseTimeMs());
            vo.setReviewStatus(r.getReviewStatus());
            vo.setReviewNote(r.getReviewNote());
            vo.setCreatedAt(r.getCreatedAt());
            return vo;
        }).collect(Collectors.toList());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", voList);
        data.put("total", result.getTotal());
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    @Override
    public Result<?> getRecordDetail(Long userId, Long recordId) {
        AnalysisRecord record = analysisRecordMapper.selectById(recordId);
        if (record == null || !record.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "分析记录不存在");
        }

        List<AirQualityData> indoorData = loadAirQualityDataByIds(userId, record.getDataIds(), MAX_DETAIL_DATA_ROWS);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("record", record);
        result.put("indoorData", indoorData);
        return Result.success(result);
    }

    @Override
    public Result<?> deleteRecord(Long userId, Long recordId) {
        AnalysisRecord record = analysisRecordMapper.selectById(recordId);
        if (record == null || !record.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "分析记录不存在");
        }
        // 记录通过 data_ids/file_ids 数组引用数据，无其它表外键指向本表，直接删除即可
        analysisRecordMapper.deleteById(recordId);
        return Result.success("删除成功");
    }

    @Override
    public Result<?> deleteRecordsBatch(Long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "请选择要删除的分析记录");
        }
        int deleted = analysisRecordMapper.delete(new LambdaQueryWrapper<AnalysisRecord>()
                .eq(AnalysisRecord::getUserId, userId)
                .in(AnalysisRecord::getId, ids));
        return Result.success("删除成功", deleted);
    }

    private List<AirQualityData> loadAirQualityDataByIds(Long userId, Long[] ids, int maxRows) {
        if (ids == null || ids.length == 0 || maxRows <= 0) {
            return List.of();
        }
        int limit = Math.min(ids.length, maxRows);
        List<Long> bounded = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            if (ids[i] != null) {
                bounded.add(ids[i]);
            }
        }
        if (bounded.isEmpty()) {
            return List.of();
        }
        List<AirQualityData> result = new ArrayList<>(bounded.size());
        for (int start = 0; start < bounded.size(); start += DATA_QUERY_BATCH_SIZE) {
            List<Long> batch = bounded.subList(start, Math.min(start + DATA_QUERY_BATCH_SIZE, bounded.size()));
            result.addAll(airQualityDataMapper.selectList(new LambdaQueryWrapper<AirQualityData>()
                    .eq(AirQualityData::getUserId, userId)
                    .in(AirQualityData::getId, batch)));
        }
        return result;
    }

    /** 按 HJ 633-2012 分段线性插值计算各常规污染物 IAQI 并取最大值 */
    int calculateIndoorAqi(List<AirQualityData> dataList) {
        if (dataList == null || dataList.isEmpty()) {
            return 50;
        }
        int maxIaqi = -1;
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getPm25), BP_PM25));
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getPm10), BP_PM10));
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getSo2), BP_SO2));
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getNo2), BP_NO2));
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getCo), BP_CO));
        maxIaqi = Math.max(maxIaqi, iaqiOf(averageOf(dataList, AirQualityData::getO3), BP_O3));
        return maxIaqi >= 0 ? maxIaqi : 50;
    }

    private Double averageOf(List<AirQualityData> dataList,
                             java.util.function.Function<AirQualityData, BigDecimal> getter) {
        double sum = 0;
        int count = 0;
        for (AirQualityData d : dataList) {
            BigDecimal v = getter.apply(d);
            if (v != null) {
                sum += v.doubleValue();
                count++;
            }
        }
        return count > 0 ? sum / count : null;
    }

    private int iaqiOf(Double concentration, double[] breakpoints) {
        if (concentration == null) {
            return -1;
        }
        if (concentration <= 0) {
            return 0;
        }
        int last = breakpoints.length - 1;
        if (concentration >= breakpoints[last]) {
            return IAQI_LEVELS[last];
        }
        for (int i = 1; i <= last; i++) {
            if (concentration <= breakpoints[i]) {
                double bpLo = breakpoints[i - 1];
                double bpHi = breakpoints[i];
                int iaqiLo = IAQI_LEVELS[i - 1];
                int iaqiHi = IAQI_LEVELS[i];
                return (int) Math.ceil((iaqiHi - iaqiLo) / (bpHi - bpLo) * (concentration - bpLo) + iaqiLo);
            }
        }
        return IAQI_LEVELS[last];
    }

    String assessRiskLevel(int aqi, List<AirQualityData> dataList) {
        List<AirQualityData> rows = dataList != null ? dataList : List.of();
        BigDecimal hchoLimit = new BigDecimal("0.08");
        BigDecimal hchoSevere = new BigDecimal("0.24");
        BigDecimal tvocLimit = new BigDecimal("0.60");
        BigDecimal tvocSevere = new BigDecimal("1.80");
        boolean severeIndoor = rows.stream().anyMatch(d ->
                (d.getFormaldehyde() != null && d.getFormaldehyde().compareTo(hchoSevere) > 0)
                        || (d.getTvoc() != null && d.getTvoc().compareTo(tvocSevere) > 0));
        boolean exceededIndoor = rows.stream().anyMatch(d ->
                (d.getFormaldehyde() != null && d.getFormaldehyde().compareTo(hchoLimit) > 0)
                        || (d.getTvoc() != null && d.getTvoc().compareTo(tvocLimit) > 0));
        if (aqi > 200 || severeIndoor) {
            return "very_high";
        }
        if (aqi > 150 || exceededIndoor) {
            return "high";
        }
        if (aqi > 100) {
            return "medium";
        }
        return "low";
    }

    private String generateDataFeedback(List<AirQualityData> dataList) {
        if (dataList.isEmpty()) {
            return "未提供室内监测数据。建议上传包含PM2.5、PM10、甲醛等指标的Excel/CSV文件进行更准确的分析。";
        }
        long missingPm25 = dataList.stream().filter(d -> d.getPm25() == null).count();
        long missingFormaldehyde = dataList.stream().filter(d -> d.getFormaldehyde() == null).count();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("共使用 %d 条监测数据。", dataList.size()));
        if (missingPm25 > 0) sb.append(String.format(" 其中 %d 条缺少PM2.5数据。", missingPm25));
        if (missingFormaldehyde > 0) sb.append(String.format(" %d 条缺少甲醛数据。", missingFormaldehyde));
        sb.append(" 建议确保数据包含完整的指标信息以获得更准确的分析结果。");
        return sb.toString();
    }

    private String generateFallbackAnalysis(AnalysisContext ctx) {
        WeatherDataVO weather = ctx.weather();
        int indoorAqi = ctx.indoorAqi();
        int outdoorAqi = ctx.outdoorAqi();
        List<AirQualityData> dataList = ctx.indoorDataList();

        StringBuilder sb = new StringBuilder();
        sb.append("## 空气质量综合分析报告\n\n");
        sb.append("### 一、总体评估\n");
        sb.append(String.format("- 综合AQI: **%d**\n", ctx.overallAqi()));
        sb.append(String.format("- 室内AQI: **%d** | 室外AQI: **%d**（%s）\n", indoorAqi, outdoorAqi, weather.getDescription()));
        sb.append(String.format("- 城市: %s\n\n", weather.getCity()));

        sb.append("### 二、室内空气质量\n");
        if (dataList.isEmpty()) {
            sb.append("- 暂无室内监测数据，建议上传Excel/CSV格式的监测数据进行分析\n\n");
        } else {
            sb.append(String.format("- 监测数据量: %d 条\n", dataList.size()));
            sb.append(String.format("- 计算AQI: %d\n\n", indoorAqi));
        }

        sb.append("### 三、室外空气质量\n");
        sb.append(String.format("- AQI: %d（%s）\n", weather.getAqi(), weather.getDescription()));
        sb.append(String.format("- PM2.5: %s μg/m³ | PM10: %s μg/m³\n\n", weather.getPm25(), weather.getPm10()));

        sb.append("### 四、建议\n");
        if (indoorAqi < outdoorAqi) {
            sb.append("- 室内空气质量优于室外，建议关闭门窗，使用空气净化器\n");
        } else {
            sb.append("- 建议开窗通风改善室内空气质量\n");
        }
        return sb.toString();
    }

    private List<String> generateFallbackSuggestions(AnalysisContext ctx) {
        int indoorAqi = ctx.indoorAqi();
        int outdoorAqi = ctx.outdoorAqi();
        List<String> suggestions = new ArrayList<>();
        if (outdoorAqi >= 150) {
            suggestions.add("室外空气质量较差，建议关闭门窗，使用空气净化器");
        }
        if (indoorAqi > outdoorAqi && outdoorAqi < 100) {
            suggestions.add("室内空气质量差于室外且室外空气良好，建议开窗通风");
        }
        suggestions.add("建议定期监测室内空气质量，关注PM2.5和甲醛指标");
        return suggestions;
    }

    private void sendSse(SseEmitter emitter, String name, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(name).data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new StreamCancelledException(e);
        }
    }
}
