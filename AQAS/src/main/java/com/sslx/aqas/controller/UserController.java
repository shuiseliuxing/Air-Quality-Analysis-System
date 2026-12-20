package com.sslx.aqas.controller;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.ChangePasswordRequest;
import com.sslx.aqas.dto.DeleteAccountRequest;
import com.sslx.aqas.dto.MemoryUpdateDTO;
import com.sslx.aqas.dto.UserProfileUpdateDTO;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.AuthService;
import com.sslx.aqas.service.QWeatherService;
import com.sslx.aqas.service.UserMemoryService;
import com.sslx.aqas.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final AuthService authService;
    private final UserService userService;
    private final QWeatherService qWeatherService;
    private final UserMemoryService userMemoryService;

    @GetMapping("/profile")
    public Result<?> getUserProfile() {
        return authService.getUserProfile(SecurityUtils.getCurrentUserId());
    }

    @PutMapping("/profile")
    public Result<?> updateUserProfile(@RequestBody UserProfileUpdateDTO dto) {
        return authService.updateUserProfile(SecurityUtils.getCurrentUserId(), dto);
    }

    @PutMapping("/password")
    public Result<?> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        return userService.changePassword(SecurityUtils.getCurrentUserId(), request);
    }

    @PutMapping("/memory")
    public Result<?> updateMemory(@Valid @RequestBody MemoryUpdateDTO dto) {
        userMemoryService.updateMemory(SecurityUtils.getCurrentUserId(), dto.getMemory());
        return Result.success("记忆已更新");
    }

    @DeleteMapping("/account")
    public Result<?> deleteAccount(@Valid @RequestBody DeleteAccountRequest request) {
        return userService.deleteAccount(SecurityUtils.getCurrentUserId(), request.getPassword());
    }

    @GetMapping("/city")
    public Result<?> getUserCity() {
        String city = userService.getUserCity(SecurityUtils.getCurrentUserId());
        return Result.success(Map.of("city", city != null ? city : ""));
    }

    @PutMapping("/city")
    public Result<?> updateUserCity(@RequestBody Map<String, String> request) {
        String city = request.get("city");
        if (city == null || city.trim().isEmpty()) {
            return Result.fail("城市不能为空");
        }
        userService.updateUserCity(SecurityUtils.getCurrentUserId(), city);
        return Result.success("城市已更新");
    }

    @PostMapping("/location")
    public Result<?> updateLocationFromCoordinates(@RequestBody Map<String, Double> request) {
        Double longitude = request.get("longitude");
        Double latitude = request.get("latitude");

        if (longitude == null || latitude == null) {
            return Result.fail("经纬度不能为空");
        }

        try {
            // 保留精确坐标用于空气质量查询（1×1km），城市名仅作显示，存为 "名|坐标" 复合串
            String coords = String.format("%.2f,%.2f", latitude, longitude);
            String cityName = null;
            try {
                cityName = qWeatherService.getCityFromCoordinates(longitude, latitude);
            } catch (Exception e) {
                // 城市查询失败，忽略，仅用坐标
            }

            boolean hasName = cityName != null && !cityName.isEmpty();
            String stored = hasName ? cityName + "|" + coords : coords;
            userService.updateUserCity(SecurityUtils.getCurrentUserId(), stored);

            return Result.success(Map.of(
                "city", stored,
                "cityName", hasName ? cityName : "已定位",
                "longitude", longitude,
                "latitude", latitude
            ));
        } catch (Exception e) {
            return Result.fail("定位服务暂时不可用: " + e.getMessage());
        }
    }
}
