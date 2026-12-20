package com.sslx.aqas.service.impl;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.config.DeepSeekConfig;
import com.sslx.aqas.entity.AirQualityData;
import com.sslx.aqas.entity.AnalysisRecord;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.mapper.AirQualityDataMapper;
import com.sslx.aqas.mapper.AnalysisRecordMapper;
import com.sslx.aqas.mapper.FileUploadMapper;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.mapper.WarningReportMapper;
import com.sslx.aqas.service.AiQuotaService;
import com.sslx.aqas.service.AnalysisPreprocessor;
import com.sslx.aqas.service.DeepSeekService;
import com.sslx.aqas.service.SystemConfigService;
import com.sslx.aqas.service.UserMemoryService;
import com.sslx.aqas.service.WeatherCacheService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CoreBugFixTests {

    @Mock private FileUploadMapper fileUploadMapper;
    @Mock private AirQualityDataMapper airQualityDataMapper;
    @Mock private AnalysisRecordMapper analysisRecordMapper;
    @Mock private WarningReportMapper warningReportMapper;
    @Mock private UserMapper userMapper;
    @Mock private DeepSeekService deepSeekService;
    @Mock private WeatherCacheService weatherCacheService;
    @Mock private UserMemoryService userMemoryService;
    @Mock private AnalysisPreprocessor preprocessor;
    @Mock private SystemConfigService configService;
    @Mock private AiQuotaService aiQuotaService;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private ValueOperations<String, String> valueOps;
    @Mock private ThreadPoolTaskExecutor executor;
    @Mock private TransactionTemplate transactionTemplate;

    private FileUploadServiceImpl newFileService() {
        return new FileUploadServiceImpl(fileUploadMapper, airQualityDataMapper, configService, transactionTemplate);
    }

    private AnalysisServiceImpl newAnalysisService() {
        DeepSeekConfig config = new DeepSeekConfig();
        config.setModel("deepseek-flash");
        return new AnalysisServiceImpl(
                analysisRecordMapper, airQualityDataMapper, fileUploadMapper,
                deepSeekService, config, weatherCacheService, userMemoryService,
                preprocessor, configService, aiQuotaService, executor);
    }

    @Test
    void resolveFieldMapping_prefersValidSavedMappingAndIgnoresInvalidEntries() {
        FileUploadServiceImpl service = newFileService();
        List<String> headers = List.of("col_a", "col_b", "PM2.5");
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("pm25", 0);
        saved.put("pm10", "1");
        saved.put("so2", 99);
        saved.put("unknownField", 2);

        Map<String, Integer> resolved = service.resolveFieldMapping(saved, headers);
        assertEquals(Map.of("pm25", 0, "pm10", 1), resolved);
    }

    @Test
    void resolveFieldMapping_fallsBackToAutoDetectWhenSavedEmpty() {
        FileUploadServiceImpl service = newFileService();
        List<String> headers = List.of("采样时间", "PM2.5", "甲醛");

        Map<String, Integer> resolved = service.resolveFieldMapping(null, headers);
        assertEquals(Map.of("pm25", 1, "formaldehyde", 2, "sampleTime", 0), resolved);
    }

    @Test
    void mapRowToAirQualityData_distinguishesOutdoorAndIndoorChineseLabels() {
        FileUploadServiceImpl service = newFileService();
        Map<String, Integer> mapping = Map.of("locationType", 0);

        Map<String, String> outdoorCn = Map.of("位置类型", "室外");
        Map<String, String> outdoorEn = Map.of("位置类型", "Outdoor");
        Map<String, String> indoorCn = Map.of("位置类型", "室内");
        Map<String, String> indoorEn = Map.of("位置类型", "indoor");

        assertEquals("outdoor", service.mapRowToAirQualityData(outdoorCn, mapping, 1L, 1L).getLocationType());
        assertEquals("outdoor", service.mapRowToAirQualityData(outdoorEn, mapping, 1L, 1L).getLocationType());
        assertEquals("indoor", service.mapRowToAirQualityData(indoorCn, mapping, 1L, 1L).getLocationType());
        assertEquals("indoor", service.mapRowToAirQualityData(indoorEn, mapping, 1L, 1L).getLocationType());
    }

    @Test
    void calculateIndoorAqi_followsHj633PiecewiseBreakpointsAndMaxIaqi() {
        AnalysisServiceImpl service = newAnalysisService();
        assertEquals(50, service.calculateIndoorAqi(List.of()));

        AirQualityData d1 = new AirQualityData();
        d1.setPm25(new BigDecimal("35"));
        assertEquals(50, service.calculateIndoorAqi(List.of(d1)));

        AirQualityData d2 = new AirQualityData();
        d2.setPm25(new BigDecimal("75"));
        assertEquals(100, service.calculateIndoorAqi(List.of(d2)));

        AirQualityData d3 = new AirQualityData();
        d3.setPm25(new BigDecimal("35"));
        d3.setPm10(new BigDecimal("250"));
        assertEquals(150, service.calculateIndoorAqi(List.of(d3)));

        AirQualityData extreme = new AirQualityData();
        extreme.setPm25(new BigDecimal("800"));
        assertEquals(500, service.calculateIndoorAqi(List.of(extreme)));
    }

    @Test
    void assessRiskLevel_coversAllFourLevels() {
        AnalysisServiceImpl service = newAnalysisService();
        assertEquals("low", service.assessRiskLevel(80, List.of()));
        assertEquals("medium", service.assessRiskLevel(120, List.of()));
        assertEquals("high", service.assessRiskLevel(160, List.of()));
        assertEquals("very_high", service.assessRiskLevel(220, List.of()));

        AirQualityData highHcho = new AirQualityData();
        highHcho.setFormaldehyde(new BigDecimal("0.10"));
        assertEquals("high", service.assessRiskLevel(40, List.of(highHcho)));

        AirQualityData severeHcho = new AirQualityData();
        severeHcho.setFormaldehyde(new BigDecimal("0.30"));
        assertEquals("very_high", service.assessRiskLevel(40, List.of(severeHcho)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void getRecordDetail_usesBatchQueryAndFixedIndoorDataKey() {
        AnalysisServiceImpl service = newAnalysisService();
        AnalysisRecord record = new AnalysisRecord();
        record.setId(10L);
        record.setUserId(1L);
        record.setDataIds(new Long[]{101L, 102L, 103L});
        when(analysisRecordMapper.selectById(10L)).thenReturn(record);
        when(airQualityDataMapper.selectList(any())).thenReturn(List.of(new AirQualityData()));

        Result<?> result = service.getRecordDetail(1L, 10L);
        Map<String, Object> body = (Map<String, Object>) result.getData();

        assertTrue(body.containsKey("indoorData"));
        assertFalse(body.containsKey("indoorDataData"));
        verify(airQualityDataMapper, never()).selectById(any());
        verify(airQualityDataMapper, times(1)).selectList(any());
    }

    @Test
    void generateManual_releasesReportQuotaAndManualLockWhenAiQuotaExceeded() {
        ReportServiceImpl service = new ReportServiceImpl(
                warningReportMapper, userMapper, airQualityDataMapper, preprocessor,
                weatherCacheService, userMemoryService, deepSeekService, aiQuotaService,
                redisTemplate, executor, configService);
        User user = new User();
        user.setId(7L);
        user.setCity("北京");
        when(userMapper.selectById(7L)).thenReturn(user);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        when(aiQuotaService.tryAcquireReport(7L)).thenReturn(null);
        when(aiQuotaService.tryAcquire(7L)).thenReturn("今日AI调用次数已达上限（50次），请明天再试");

        Result<?> result = service.generateManual(7L);
        assertEquals(429, result.getCode());
        verify(aiQuotaService, times(1)).releaseReport(7L);
        verify(redisTemplate, times(1)).delete("aqas:report:manual:7");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aiQuotaService_usesAtomicLuaScript() {
        AiQuotaService service = new AiQuotaService(redisTemplate, configService);
        when(configService.getInt("ai.daily.limit", 50)).thenReturn(2);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(1L, 3L);

        assertNull(service.tryAcquire(9L));
        assertNotNull(service.tryAcquire(9L));
    }
}
