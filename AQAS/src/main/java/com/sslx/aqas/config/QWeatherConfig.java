package com.sslx.aqas.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "qweather")
public class QWeatherConfig {
    private String apiHost;
    private String geoUrl;
    private JwtConfig jwt = new JwtConfig();
    
    public String getAirQualityUrl() {
        return "https://" + apiHost + "/airquality/v1";
    }
    
    public String getWeatherUrl() {
        return "https://" + apiHost + "/weather/v1";
    }
    
    @Data
    public static class JwtConfig {
        private String kid;
        private String iss;
        private String sub;
        private String privateKeyPath;
    }
}
