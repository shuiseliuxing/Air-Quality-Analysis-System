package com.sslx.aqas.service;

import com.sslx.aqas.entity.AirQualityData;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Function;

/**
 * 分析前的数据预处理：小数据量把原始行直接给 AI，
 * 大数据量降级为"概况 + 各指标统计 + 代表性抽样"，避免 prompt 超出模型上下文。
 * 阈值来自 system_config：analysis.raw.max-rows / analysis.raw.max-chars / analysis.sample.rows。
 */
@Component
@RequiredArgsConstructor
public class AnalysisPreprocessor {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String LIMITS_STANDARD = "GB 3095-2012 二级(24h, O3为8h) / GB/T 18883-2022";

    public record ColumnStats(String field, String label, String unit, int count,
                              double mean, double min, double max,
                              double p50, double p90, double p95,
                              Double limit, long exceededCount, double exceedRate) {}

    public record PreprocessResult(boolean rawMode, int rowCount, String dataBlock,
                                   Map<String, Object> statsData) {}

    private record FieldDef(String field, String label, String unit, Double limit,
                            Function<AirQualityData, BigDecimal> getter) {}

    private static final List<FieldDef> FIELDS = List.of(
            new FieldDef("pm25", "PM2.5", "µg/m³", 75.0, AirQualityData::getPm25),
            new FieldDef("pm10", "PM10", "µg/m³", 150.0, AirQualityData::getPm10),
            new FieldDef("so2", "二氧化硫(SO2)", "µg/m³", 150.0, AirQualityData::getSo2),
            new FieldDef("no2", "二氧化氮(NO2)", "µg/m³", 80.0, AirQualityData::getNo2),
            new FieldDef("co", "一氧化碳(CO)", "mg/m³", 4.0, AirQualityData::getCo),
            new FieldDef("o3", "臭氧(O3)", "µg/m³", 160.0, AirQualityData::getO3),
            new FieldDef("formaldehyde", "甲醛", "mg/m³", 0.08, AirQualityData::getFormaldehyde),
            new FieldDef("tvoc", "TVOC", "mg/m³", 0.60, AirQualityData::getTvoc),
            new FieldDef("temperature", "温度", "℃", null, AirQualityData::getTemperature),
            new FieldDef("humidity", "湿度", "%", null, AirQualityData::getHumidity));

    private final SystemConfigService configService;

    public PreprocessResult preprocess(List<AirQualityData> rows) {
        if (rows == null || rows.isEmpty()) {
            return new PreprocessResult(true, 0, "【室内数据】\n暂无室内监测数据",
                    buildStatsData("raw", 0, null, null, List.of(), List.of()));
        }

        List<FieldDef> present = FIELDS.stream()
                .filter(f -> rows.stream().anyMatch(r -> f.getter().apply(r) != null))
                .toList();
        List<String> cities = rows.stream()
                .map(AirQualityData::getCity)
                .filter(c -> c != null && !c.isBlank())
                .distinct().limit(5).toList();
        LocalDateTime minTime = rows.stream().map(AirQualityData::getSampleTime)
                .filter(Objects::nonNull).min(LocalDateTime::compareTo).orElse(null);
        LocalDateTime maxTime = rows.stream().map(AirQualityData::getSampleTime)
                .filter(Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);

        String csv = serializeRows(rows, present, minTime != null, !cities.isEmpty());
        int maxRows = configService.getInt("analysis.raw.max-rows", 100);
        int maxChars = configService.getInt("analysis.raw.max-chars", 8000);
        boolean rawMode = rows.size() <= maxRows && csv.length() <= maxChars;

        List<ColumnStats> stats = computeStats(rows, present);
        Map<String, Object> statsData = buildStatsData(rawMode ? "raw" : "preprocessed",
                rows.size(), minTime, maxTime, cities, stats);

        String dataBlock = rawMode
                ? "【室内数据】\n共 " + rows.size() + " 行原始监测数据：\n" + csv
                : buildSummaryBlock(rows, present, stats, cities, minTime, maxTime);
        return new PreprocessResult(rawMode, rows.size(), dataBlock, statsData);
    }

    private String buildSummaryBlock(List<AirQualityData> rows, List<FieldDef> present,
                                     List<ColumnStats> stats, List<String> cities,
                                     LocalDateTime minTime, LocalDateTime maxTime) {
        StringBuilder sb = new StringBuilder();
        sb.append("【室内数据】\n数据量较大，以下为预处理后的概况、统计与代表性抽样：\n\n");
        sb.append("◆ 数据概况\n");
        sb.append("- 数据行数: ").append(rows.size()).append("\n");
        if (minTime != null && maxTime != null) {
            sb.append("- 时间范围: ").append(TIME_FMT.format(minTime))
              .append(" ~ ").append(TIME_FMT.format(maxTime)).append("\n");
        }
        if (!cities.isEmpty()) {
            sb.append("- 涉及城市: ").append(String.join("、", cities)).append("\n");
        }

        sb.append("\n◆ 各指标统计（限值标准: ").append(LIMITS_STANDARD).append("）\n");
        for (ColumnStats s : stats) {
            sb.append("- ").append(s.label())
              .append(": 有效值 ").append(s.count()).append(" 个, 均值 ").append(fmt(s.mean(), s.unit()))
              .append(", 最小 ").append(fmt(s.min(), s.unit()))
              .append(", 最大 ").append(fmt(s.max(), s.unit()))
              .append(", 中位数 ").append(fmt(s.p50(), s.unit()))
              .append(", P90 ").append(fmt(s.p90(), s.unit()))
              .append(", P95 ").append(fmt(s.p95(), s.unit()));
            if (s.limit() != null) {
                sb.append(String.format(", 超标率 %.1f%%（%d 条超过限值 %s %s）",
                        s.exceedRate(), s.exceededCount(), fmt(s.limit(), s.unit()), s.unit()));
            }
            sb.append("\n");
        }

        List<AirQualityData> samples = sampleRows(rows);
        sb.append("\n◆ 代表性样本数据（前5行+后5行+等间隔抽样，共 ").append(samples.size()).append(" 行）\n");
        sb.append(serializeRows(samples, present, minTime != null, !cities.isEmpty()));
        sb.append("\n注: 数据量较大，以上为预处理后的统计摘要与抽样，请基于统计特征进行分析。\n");
        return sb.toString();
    }

    /** CSV 风格序列化，只输出文件里实际存在的列；raw 模式与样例行共用 */
    private String serializeRows(List<AirQualityData> rows, List<FieldDef> present,
                                 boolean hasTime, boolean hasCity) {
        StringBuilder sb = new StringBuilder();
        StringJoiner header = new StringJoiner(",");
        if (hasTime) header.add("采样时间");
        if (hasCity) header.add("城市");
        present.forEach(f -> header.add(f.label()));
        sb.append(header).append("\n");

        for (AirQualityData row : rows) {
            StringJoiner line = new StringJoiner(",");
            if (hasTime) line.add(row.getSampleTime() != null ? TIME_FMT.format(row.getSampleTime()) : "");
            if (hasCity) line.add(row.getCity() != null ? row.getCity() : "");
            for (FieldDef f : present) {
                BigDecimal v = f.getter().apply(row);
                line.add(v != null ? v.stripTrailingZeros().toPlainString() : "");
            }
            sb.append(line).append("\n");
        }
        return sb.toString();
    }

    private List<ColumnStats> computeStats(List<AirQualityData> rows, List<FieldDef> present) {
        List<ColumnStats> result = new ArrayList<>();
        for (FieldDef f : present) {
            double[] values = rows.stream().map(f.getter())
                    .filter(Objects::nonNull).mapToDouble(BigDecimal::doubleValue).toArray();
            if (values.length == 0) continue;

            double[] sorted = values.clone();
            Arrays.sort(sorted);
            double sum = 0;
            for (double v : values) sum += v;
            long exceeded = 0;
            if (f.limit() != null) {
                for (double v : values) {
                    if (v > f.limit()) exceeded++;
                }
            }
            double exceedRate = f.limit() != null ? round(exceeded * 100.0 / values.length, 1) : 0;

            result.add(new ColumnStats(f.field(), f.label(), f.unit(), values.length,
                    round(sum / values.length, 3), round(sorted[0], 3), round(sorted[sorted.length - 1], 3),
                    percentile(sorted, 50), percentile(sorted, 90), percentile(sorted, 95),
                    f.limit(), exceeded, exceedRate));
        }
        return result;
    }

    /** 按 sampleTime 排序后取 前5 + 后5 + 等间隔中间行，总数受 analysis.sample.rows 控制 */
    private List<AirQualityData> sampleRows(List<AirQualityData> rows) {
        int n = rows.size();
        int sampleTotal = Math.max(3, configService.getInt("analysis.sample.rows", 20));
        List<AirQualityData> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(AirQualityData::getSampleTime,
                Comparator.nullsFirst(Comparator.naturalOrder())));

        int head = Math.min(5, Math.max(1, n / 4));
        int middle = Math.max(0, sampleTotal - 2 * head);
        Set<Integer> indices = new LinkedHashSet<>();
        for (int i = 0; i < head; i++) indices.add(i);
        for (int i = n - head; i < n; i++) indices.add(i);
        for (int k = 1; k <= middle; k++) {
            indices.add((int) Math.round(k * (double) (n - 1) / (middle + 1)));
        }
        return indices.stream().sorted().map(sorted::get).toList();
    }

    private Map<String, Object> buildStatsData(String mode, int rowCount,
                                               LocalDateTime minTime, LocalDateTime maxTime,
                                               List<String> cities, List<ColumnStats> stats) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mode", mode);
        data.put("rowCount", rowCount);
        if (minTime != null && maxTime != null) {
            data.put("timeRange", Map.of("start", TIME_FMT.format(minTime), "end", TIME_FMT.format(maxTime)));
        }
        if (cities != null && !cities.isEmpty()) {
            data.put("cities", cities);
        }
        data.put("columnStats", stats.stream().map(this::statsToMap).toList());
        data.put("limitsStandard", LIMITS_STANDARD);
        return data;
    }

    private Map<String, Object> statsToMap(ColumnStats s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("field", s.field());
        m.put("label", s.label());
        m.put("unit", s.unit());
        m.put("count", s.count());
        m.put("mean", s.mean());
        m.put("min", s.min());
        m.put("max", s.max());
        m.put("p50", s.p50());
        m.put("p90", s.p90());
        m.put("p95", s.p95());
        m.put("limit", s.limit());
        m.put("exceededCount", s.exceededCount());
        m.put("exceedRate", s.exceedRate());
        return m;
    }

    /** 百分位数取 nearest-rank：idx = ceil(p/100 * n) - 1 */
    private double percentile(double[] sorted, double p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        idx = Math.max(0, Math.min(sorted.length - 1, idx));
        return round(sorted[idx], 3);
    }

    private double round(double v, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(v * factor) / factor;
    }

    private String fmt(double v, String unit) {
        int decimals = unit.startsWith("mg") ? 3 : 1;
        return String.format("%." + decimals + "f", v);
    }
}
