package com.sslx.aqas.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sslx.aqas.config.QWeatherConfig;
import com.sslx.aqas.utils.QWeatherJwtUtils;
import com.sslx.aqas.vo.WeatherDataVO;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.DefaultUriBuilderFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPInputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class QWeatherService {

    private final QWeatherConfig config;
    private final QWeatherJwtUtils jwtUtils;
    private final RestTemplate restTemplate = newRestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 两处偏离 RestTemplate 默认行为：
     * 1）和风天气的错误响应体同样是 gzip 压缩的，默认错误处理器抛出的异常信息里只会看到乱码，
     * 改为不抛异常，交由 executeGet 按状态码统一处理并打印可读的响应内容；
     * 2）调用方已自行完成 URL 编码，默认编码模式会把 % 再编码成 %25，城市名查询会退化成
     * 和风天气无法识别的字符串，而它对这种情况不报错、直接返回一个毫不相干的城市。
     */
    private static RestTemplate newRestTemplate() {
        // 无超时时一次 API 挂起会永久占死调用线程（报告生成/分析/对话取天气都经此）
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        RestTemplate template = new RestTemplate(factory);
        template.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }
        });
        DefaultUriBuilderFactory uriFactory = new DefaultUriBuilderFactory();
        uriFactory.setEncodingMode(DefaultUriBuilderFactory.EncodingMode.NONE);
        template.setUriTemplateHandler(uriFactory);
        return template;
    }

    // ================= 响应模型 =================

    /** GeoAPI城市搜索，仍是旧格式：code + location数组 */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CityLookupResponse {
        private String code;
        private List<CityInfo> location;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class CityInfo {
            private String name;
            private String id;
            private String lat;
            private String lon;
            private String adm1;
            private String adm2;
            private String country;
        }
    }

    /**
     * 新版空气质量API /airquality/v1/current/{lat}/{lon}
     * 无code字段，成功与否由HTTP状态码判断
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AirQualityResponse {
        private List<AirQualityIndex> indexes;
        private List<Pollutant> pollutants;

        /** 优先取中国国标cn-mee，否则取第一个指数 */
        public AirQualityIndex getLocalIndex() {
            if (indexes == null || indexes.isEmpty()) {
                return null;
            }
            for (AirQualityIndex index : indexes) {
                if ("cn-mee".equals(index.getCode())) {
                    return index;
                }
            }
            return indexes.get(0);
        }

        public Pollutant getPollutant(String code) {
            if (pollutants == null) {
                return null;
            }
            for (Pollutant pollutant : pollutants) {
                if (code.equals(pollutant.getCode())) {
                    return pollutant;
                }
            }
            return null;
        }
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AirQualityIndex {
        private String code;
        private String name;
        private Double aqi;
        private String aqiDisplay;
        private String level;
        private String category;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Pollutant {
        private String code;
        private String name;
        private Concentration concentration;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Concentration {
            private Double value;
            private String unit;
        }
    }

    /**
     * 新版实时天气API /weather/v1/current/{lat}/{lon}
     * 注意humidity是0-1的小数，不是百分数
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WeatherCurrentResponse {
        private Condition condition;
        private ValueUnit temperature;
        private Double humidity;
        private Wind wind;

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Condition {
            private String text;
            private String code;
        }

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class ValueUnit {
            private Double value;
            private String unit;
        }

        @Data
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Wind {
            private ValueUnit speed;
        }
    }

    // ================= 对外方法 =================

    public WeatherDataVO getWeatherData(String cityName) {
        try {
            // 手动选择存为“上级市/区”两段，用 adm 限定上级行政区，避免重名区县（如朝阳区）查错城市
            String location = cityName;
            String adm = null;
            int slash = cityName.indexOf('/');
            if (slash > 0 && slash < cityName.length() - 1) {
                adm = cityName.substring(0, slash);
                location = cityName.substring(slash + 1);
            }
            CityLookupResponse.CityInfo city = lookupCity(location, adm);
            if (city == null || city.getLat() == null || city.getLon() == null) {
                log.warn("城市未找到: {}", cityName);
                return null;
            }
            return fetchByCoordinates(city.getName(),
                    Double.parseDouble(city.getLon()), Double.parseDouble(city.getLat()));
        } catch (Exception e) {
            log.error("获取天气数据失败: city={}, {}", cityName, e.getMessage(), e);
            return null;
        }
    }

    public WeatherDataVO getWeatherDataByCoordinates(double longitude, double latitude) {
        return fetchByCoordinates(String.format("%.2f,%.2f", latitude, longitude), longitude, latitude);
    }

    public String getCityFromCoordinates(double longitude, double latitude) {
        String url = String.format("%s/city/lookup?location=%.4f,%.4f",
                config.getGeoUrl(), longitude, latitude);
        try {
            String json = executeGet(url);
            if (json == null) {
                return null;
            }
            CityLookupResponse lookup = objectMapper.readValue(json, CityLookupResponse.class);
            if ("200".equals(lookup.getCode()) && lookup.getLocation() != null && !lookup.getLocation().isEmpty()) {
                return lookup.getLocation().get(0).getName();
            }
            log.warn("反向地理编码无结果: code={}", lookup.getCode());
        } catch (Exception e) {
            log.error("反向地理编码失败: {}", e.getMessage());
        }
        return null;
    }

    // ================= 内部实现 =================

    private WeatherDataVO fetchByCoordinates(String displayName, double longitude, double latitude) {
        log.info("获取实时数据: location={}, lon={}, lat={}", displayName, longitude, latitude);
        try {
            AirQualityResponse air = getAirQuality(latitude, longitude);
            AirQualityIndex localIndex = air != null ? air.getLocalIndex() : null;
            if (localIndex == null || localIndex.getAqi() == null) {
                log.warn("空气质量数据为空: {}", displayName);
                return null;
            }
            WeatherCurrentResponse weather = getWeatherCurrent(latitude, longitude);
            WeatherDataVO vo = buildWeatherDataVO(displayName, air, weather);
            log.info("实时数据获取成功: AQI={}, 类别={}, PM2.5={}, PM10={}, 温度={}, 湿度={}, 风速={}",
                    vo.getAqi(), vo.getDescription(), vo.getPm25(), vo.getPm10(),
                    vo.getTemperature(), vo.getHumidity(), vo.getWindSpeed());
            return vo;
        } catch (Exception e) {
            log.error("获取实时数据失败: {}", e.getMessage(), e);
            return null;
        }
    }

    private AirQualityResponse getAirQuality(double latitude, double longitude) throws Exception {
        String url = String.format("%s/current/%.2f/%.2f",
                config.getAirQualityUrl(), latitude, longitude);
        String json = executeGet(url);
        if (json == null) {
            return null;
        }
        return objectMapper.readValue(json, AirQualityResponse.class);
    }

    private WeatherCurrentResponse getWeatherCurrent(double latitude, double longitude) {
        String url = String.format("%s/current/%.2f/%.2f",
                config.getWeatherUrl(), latitude, longitude);
        try {
            String json = executeGet(url);
            if (json == null) {
                return null;
            }
            return objectMapper.readValue(json, WeatherCurrentResponse.class);
        } catch (Exception e) {
            log.warn("实时天气获取失败: {}", e.getMessage());
            return null;
        }
    }

    private CityLookupResponse.CityInfo lookupCity(String cityName, String adm) throws Exception {
        StringBuilder url = new StringBuilder(String.format("%s/city/lookup?location=%s&number=1",
                config.getGeoUrl(),
                URLEncoder.encode(cityName, StandardCharsets.UTF_8).replace("+", "%20")));
        if (adm != null && !adm.isBlank()) {
            url.append("&adm=").append(URLEncoder.encode(adm, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        String json = executeGet(url.toString());
        if (json == null) {
            return null;
        }
        CityLookupResponse lookup = objectMapper.readValue(json, CityLookupResponse.class);
        if ("200".equals(lookup.getCode()) && lookup.getLocation() != null && !lookup.getLocation().isEmpty()) {
            return lookup.getLocation().get(0);
        }
        log.warn("城市查询无结果: city={}, adm={}, code={}", cityName, adm, lookup.getCode());
        return null;
    }

    /**
     * 和风天气API响应始终为gzip压缩（官方最佳实践"处理Gzip"），
     * RestTemplate不会自动解压，需按byte[]接收后手动解压。
     */
    private String executeGet(String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtUtils.generateToken());
        headers.set("Accept-Encoding", "gzip");
        try {
            ResponseEntity<byte[]> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                String body = response.getBody() != null ? decodeBody(response) : "";
                log.warn("API响应异常: url={}, status={}, 响应={}", url, response.getStatusCode(),
                        body.length() > 300 ? body.substring(0, 300) : body);
                return null;
            }
            return decodeBody(response);
        } catch (Exception e) {
            log.error("API调用失败: url={}, {}", url, e.getMessage());
            return null;
        }
    }

    private String decodeBody(ResponseEntity<byte[]> response) throws Exception {
        byte[] body = response.getBody();
        String encoding = response.getHeaders().getFirst("Content-Encoding");
        if (encoding != null && encoding.toLowerCase().contains("gzip")) {
            body = gunzip(body);
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private byte[] gunzip(byte[] data) throws Exception {
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(data));
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int len;
            while ((len = gis.read(buffer)) != -1) {
                bos.write(buffer, 0, len);
            }
            return bos.toByteArray();
        }
    }

    private WeatherDataVO buildWeatherDataVO(String cityName, AirQualityResponse air, WeatherCurrentResponse weather) {
        AirQualityIndex index = air.getLocalIndex();
        Integer aqi = (int) Math.round(index.getAqi());
        String category = index.getCategory() != null ? index.getCategory() : "未知";

        BigDecimal pm25 = pollutantValue(air.getPollutant("pm2p5"));
        BigDecimal pm10 = pollutantValue(air.getPollutant("pm10"));

        BigDecimal temperature = null;
        BigDecimal humidity = null;
        BigDecimal windSpeed = null;
        if (weather != null) {
            if (weather.getTemperature() != null && weather.getTemperature().getValue() != null) {
                temperature = BigDecimal.valueOf(weather.getTemperature().getValue())
                        .setScale(1, RoundingMode.HALF_UP);
            }
            if (weather.getHumidity() != null) {
                humidity = BigDecimal.valueOf(weather.getHumidity() * 100)
                        .setScale(0, RoundingMode.HALF_UP);
            }
            if (weather.getWind() != null && weather.getWind().getSpeed() != null
                    && weather.getWind().getSpeed().getValue() != null) {
                windSpeed = BigDecimal.valueOf(weather.getWind().getSpeed().getValue())
                        .setScale(1, RoundingMode.HALF_UP);
            }
        }

        return new WeatherDataVO(cityName, aqi, pm25, pm10, temperature, humidity, windSpeed, category);
    }

    private BigDecimal pollutantValue(Pollutant pollutant) {
        if (pollutant == null || pollutant.getConcentration() == null
                || pollutant.getConcentration().getValue() == null) {
            return null;
        }
        return BigDecimal.valueOf(pollutant.getConcentration().getValue())
                .setScale(1, RoundingMode.HALF_UP);
    }
}
