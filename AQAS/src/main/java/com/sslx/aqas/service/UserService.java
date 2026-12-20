package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.ChangePasswordRequest;

public interface UserService {
    String getUserCity(Long userId);
    void updateUserCity(Long userId, String city);
    Result<?> deleteAccount(Long userId, String rawPassword);
    Result<?> changePassword(Long userId, ChangePasswordRequest request);
}
