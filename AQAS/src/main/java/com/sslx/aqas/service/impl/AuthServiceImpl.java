package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.dto.LoginRequest;
import com.sslx.aqas.dto.LoginResponse;
import com.sslx.aqas.dto.RegisterRequest;
import com.sslx.aqas.dto.UserProfileUpdateDTO;
import com.sslx.aqas.entity.AnalysisRecord;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.mapper.AnalysisRecordMapper;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.service.AuthService;
import com.sslx.aqas.service.ReportService;
import com.sslx.aqas.utils.JwtUtils;
import com.sslx.aqas.vo.UserProfileVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final AnalysisRecordMapper analysisRecordMapper;
    private final ReportService reportService;

    @Override
    public Result<?> login(LoginRequest request) {
        // 1. 根据用户名查询用户
        User user = userMapper.findByUsername(request.getUsername());
        if (user == null) {
            return Result.fail(ResultCode.USERNAME_OR_PASSWORD_ERROR);
        }

        // 2. 检查用户状态
        if (user.getStatus() != null && user.getStatus() == 0) {
            return Result.fail(ResultCode.ACCOUNT_DISABLED);
        }

        // 3. 验证密码
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            return Result.fail(ResultCode.USERNAME_OR_PASSWORD_ERROR);
        }

        // 4. 更新最后登录时间
        userMapper.updateLastLoginAt(user.getId(), LocalDateTime.now());

        // 当日首登触发融合报告（内部异步+去重，绝不影响登录）
        try {
            reportService.onLogin(user.getId());
        } catch (Exception e) {
            log.warn("登录报告触发失败（不影响登录）: {}", e.getMessage());
        }

        // 5. 生成JWT Token
        String token = jwtUtils.generateToken(user.getUsername(), user.getRole(), user.getId());

        // 6. 构建响应
        LoginResponse response = new LoginResponse(
                token,
                user.getUsername(),
                user.getRole(),
                user.getId(),
                user.getFirstLogin() != null && user.getFirstLogin()
        );
        
        return Result.success(ResultCode.LOGIN_SUCCESS, response);
    }

    @Override
    public Result<?> register(RegisterRequest request) {
        // 1. 检查用户名是否已存在
        User existingUser = userMapper.findByUsername(request.getUsername());
        if (existingUser != null) {
            return Result.fail(ResultCode.USERNAME_ALREADY_EXISTS);
        }

        // 2. 检查邮箱是否已存在
        existingUser = userMapper.findByEmail(request.getEmail());
        if (existingUser != null) {
            return Result.fail(ResultCode.EMAIL_ALREADY_EXISTS);
        }

        // 3. 创建新用户
        User newUser = new User();
        newUser.setUsername(request.getUsername());
        newUser.setEmail(request.getEmail());
        newUser.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        newUser.setRole("USER"); // 使用大写，符合数据库约束
        newUser.setStatus(1);
        newUser.setFirstLogin(true);
        newUser.setCreatedAt(LocalDateTime.now());
        newUser.setLastLoginAt(LocalDateTime.now());

        // 4. 插入数据库
        int rows = userMapper.insert(newUser);
        if (rows > 0) {
            return Result.success(ResultCode.REGISTER_SUCCESS, "注册成功");
        } else {
            return Result.fail(ResultCode.INTERNAL_ERROR, "注册失败，请稍后重试");
        }
    }

    @Override
    public Result<?> getUserProfile(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND);
        }

        // 转换为VO
        UserProfileVO vo = new UserProfileVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setRole(user.getRole());
        vo.setStatus(user.getStatus());
        vo.setFirstLogin(user.getFirstLogin());
        vo.setRoomArea(user.getRoomArea());
        vo.setVentilation(user.getVentilation());
        vo.setSensitivePeople(user.getSensitivePeople());
        vo.setHealthFocus(user.getHealthFocus());
        vo.setCity(user.getCity());
        vo.setEnvironmentType(user.getEnvironmentType());
        vo.setCreatedAt(user.getCreatedAt());
        vo.setLastLoginAt(user.getLastLoginAt());
        vo.setMemory(user.getMemory());
        vo.setAnalysisCount(analysisRecordMapper.selectCount(
                new LambdaQueryWrapper<AnalysisRecord>().eq(AnalysisRecord::getUserId, userId)));

        return Result.success(vo);
    }

    @Override
    public Result<?> updateUserProfile(Long userId, UserProfileUpdateDTO dto) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND);
        }

        if (dto.getRoomArea() != null && (dto.getRoomArea() <= 0 || dto.getRoomArea() > 10000)) {
            return Result.fail(ResultCode.BAD_REQUEST, "房间面积需在 0 到 10000 平方米之间");
        }
        String ventilation = dto.getVentilation() != null ? dto.getVentilation().trim() : "";
        if (!ventilation.isEmpty() && !Set.of("good", "medium", "poor").contains(ventilation)) {
            return Result.fail(ResultCode.BAD_REQUEST, "通风情况参数无效");
        }
        String envType = dto.getEnvironmentType() != null ? dto.getEnvironmentType().trim() : "";

        // 更新用户信息（未传 city 时保留原有城市及定位坐标，避免被清空）
        user.setRoomArea(dto.getRoomArea());
        user.setVentilation(ventilation.isEmpty() ? null : ventilation);
        user.setSensitivePeople(dto.getSensitivePeople() != null ? dto.getSensitivePeople() : List.of());
        user.setHealthFocus(dto.getHealthFocus() != null ? dto.getHealthFocus() : List.of());
        if (dto.getCity() != null) {
            user.setCity(dto.getCity().isBlank() ? null : dto.getCity().trim());
        }
        user.setEnvironmentType(envType.isEmpty() ? null : envType);
        user.setFirstLogin(false); // 完善信息后标记为非首次登录

        int rows = userMapper.updateUserProfile(user);
        if (rows > 0) {
            return Result.success(ResultCode.SUCCESS, "用户信息更新成功");
        } else {
            return Result.fail(ResultCode.INTERNAL_ERROR, "用户信息更新失败");
        }
    }
}
