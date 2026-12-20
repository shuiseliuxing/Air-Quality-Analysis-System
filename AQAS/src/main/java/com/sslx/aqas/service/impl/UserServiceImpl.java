package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.dto.ChangePasswordRequest;
import com.sslx.aqas.entity.FileUpload;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.mapper.FileUploadMapper;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;
    private final FileUploadMapper fileUploadMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public String getUserCity(Long userId) {
        User user = userMapper.selectById(userId);
        return user != null ? user.getCity() : null;
    }

    @Override
    public void updateUserCity(Long userId, String city) {
        UpdateWrapper<User> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", userId).set("city", city);
        userMapper.update(null, wrapper);
    }

    @Override
    public Result<?> deleteAccount(Long userId, String rawPassword) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND);
        }
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            return Result.fail(ResultCode.BAD_REQUEST, "当前密码错误");
        }
        // 数据库级联只清数据行，磁盘上的上传文件要先显式删除（同 AdminController.deleteUser）
        List<FileUpload> files = fileUploadMapper.selectList(
                new LambdaQueryWrapper<FileUpload>().eq(FileUpload::getUserId, userId));
        for (FileUpload f : files) {
            try { Files.deleteIfExists(Paths.get(f.getStoredPath())); } catch (IOException ignored) {}
        }
        userMapper.deleteById(userId);
        return Result.success("账号已注销");
    }

    @Override
    public Result<?> changePassword(Long userId, ChangePasswordRequest request) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return Result.fail(ResultCode.USER_NOT_FOUND);
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            return Result.fail(ResultCode.BAD_REQUEST, "原密码错误");
        }
        if (request.getNewPassword().equals(request.getOldPassword())) {
            return Result.fail(ResultCode.BAD_REQUEST, "新密码不能与原密码相同");
        }
        userMapper.updatePassword(userId, passwordEncoder.encode(request.getNewPassword()));
        return Result.success("密码修改成功");
    }
}
