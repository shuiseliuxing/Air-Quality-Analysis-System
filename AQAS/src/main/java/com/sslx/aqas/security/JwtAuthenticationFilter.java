package com.sslx.aqas.security;

import com.sslx.aqas.entity.User;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.utils.JwtUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JWT认证过滤器 - 从请求头中提取并验证JWT Token
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtils jwtUtils;
    private final UserMapper userMapper;

    private static final long ACTIVE_WRITE_INTERVAL_MS = 60_000;
    private static final int MAX_ACTIVE_CACHE_SIZE = 1_000;
    private final Map<Long, Long> lastActiveWrite = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String token = extractToken(request);

        if (StringUtils.hasText(token) && jwtUtils.validateToken(token)) {
            String username = jwtUtils.getUsernameFromToken(token);
            String role = jwtUtils.getRoleFromToken(token);
            Long userId = jwtUtils.getUserIdFromToken(token);

            // JWT 只验签名，删除/禁用要立即生效必须以数据库用户状态为准
            User user = userMapper.selectById(userId);
            if (user != null && (user.getStatus() == null || user.getStatus() != 0)) {
                // 以数据库中的最新角色为准，避免角色变更后旧 Token 仍沿用原权限
                String effectiveRole = StringUtils.hasText(user.getRole()) ? user.getRole() : role;
                List<SimpleGrantedAuthority> authorities = List.of(
                        new SimpleGrantedAuthority("ROLE_" + effectiveRole.toUpperCase())
                );

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(username, null, authorities);

                // 将userId存入details，方便后续获取
                authentication.setDetails(new AuthUserDetails(userId, username, effectiveRole));

                SecurityContextHolder.getContext().setAuthentication(authentication);

                touchLastActive(userId);
            }
        }

        filterChain.doFilter(request, response);
    }

    /** 在线心跳：前端 60s 未读轮询即心跳源，节流写库，失败绝不影响认证 */
    private void touchLastActive(Long userId) {
        long now = System.currentTimeMillis();
        Long last = lastActiveWrite.get(userId);
        if (last != null && now - last < ACTIVE_WRITE_INTERVAL_MS) {
            return;
        }
        if (lastActiveWrite.size() > MAX_ACTIVE_CACHE_SIZE) {
            lastActiveWrite.entrySet().removeIf(entry -> now - entry.getValue() >= ACTIVE_WRITE_INTERVAL_MS);
        }
        lastActiveWrite.put(userId, now);
        try {
            userMapper.updateLastActiveAt(userId, LocalDateTime.now());
        } catch (Exception ignored) {
        }
    }

    /**
     * 从请求头中提取Bearer Token
     */
    private String extractToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}
