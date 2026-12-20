package com.sslx.aqas.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class WeatherDataVO {
    private String city;
    private Integer aqi;
    private BigDecimal pm25;
    private BigDecimal pm10;
    private BigDecimal temperature;
    private BigDecimal humidity;
    private BigDecimal windSpeed;
    private String description;
}
