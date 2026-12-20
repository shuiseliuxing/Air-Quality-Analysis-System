package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.LoginRequest;
import com.sslx.aqas.dto.RegisterRequest;
import com.sslx.aqas.dto.UserProfileUpdateDTO;

/**
 * 认证服务接口
 */
public interface AuthService {

    /**
     * 用户登录
     *
     * @param request 登录请求
     * @return 包含Token和角色信息的响应
     */
    Result<?> login(LoginRequest request);

    /**
     * 用户注册
     *
     * @param request 注册请求
     * @return 注册结果
     */
    Result<?> register(RegisterRequest request);

    /**
     * 获取用户信息
     *
     * @param userId 用户ID
     * @return 用户信息
     */
    Result<?> getUserProfile(Long userId);

    /**
     * 更新用户信息（首次登录完善资料）
     *
     * @param userId 用户ID
     * @param dto    用户信息更新DTO
     * @return 更新结果
     */
    Result<?> updateUserProfile(Long userId, UserProfileUpdateDTO dto);
}
