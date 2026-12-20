package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 用户Mapper接口
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {

    /**
     * 根据用户名查询用户（查询所有字段）
     */
    @Select("SELECT * FROM users WHERE username = #{username}")
    User findByUsername(String username);

    /**
     * 根据邮箱查询用户（查询所有字段）
     */
    @Select("SELECT * FROM users WHERE email = #{email}")
    User findByEmail(String email);

    /**
     * 插入新用户
     */
    @Insert("INSERT INTO users (username, email, password_hash, role, status, first_login, created_at, last_login_at) " +
            "VALUES (#{username}, #{email}, #{passwordHash}, #{role}, #{status}, #{firstLogin}, #{createdAt}, #{lastLoginAt})")
    int insert(User user);

    /**
     * 更新用户最后登录时间
     */
    @Update("UPDATE users SET last_login_at = #{lastLoginAt} WHERE id = #{id}")
    int updateLastLoginAt(Long id, LocalDateTime lastLoginAt);

    /**
     * 更新用户最后活跃时间（在线心跳，过滤器节流调用）
     */
    @Update("UPDATE users SET last_active_at = #{lastActiveAt} WHERE id = #{id}")
    int updateLastActiveAt(Long id, LocalDateTime lastActiveAt);

    /**
     * 更新用户信息（首次登录完善资料）
     */
    @Update("UPDATE users SET " +
            "room_area = #{roomArea}, " +
            "ventilation = #{ventilation}, " +
            "sensitive_people = #{sensitivePeople,typeHandler=com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler}, " +
            "health_focus = #{healthFocus,typeHandler=com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler}, " +
            "city = #{city}, " +
            "environment_type = #{environmentType}, " +
            "first_login = #{firstLogin} " +
            "WHERE id = #{id}")
    int updateUserProfile(User user);

    /**
     * 更新用户密码
     */
    @Update("UPDATE users SET password_hash = #{passwordHash} WHERE id = #{id}")
    int updatePassword(Long id, String passwordHash);
}
