package com.sslx.aqas.service;

import com.sslx.aqas.entity.OperationLog;
import com.sslx.aqas.mapper.OperationLogMapper;
import com.sslx.aqas.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 审核与管理操作审计日志服务，写入已有 operation_log 表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final OperationLogMapper operationLogMapper;

    public void record(String module, String action, String targetType, Long targetId, Map<String, Object> detail) {
        try {
            OperationLog entry = new OperationLog();
            try {
                entry.setUserId(SecurityUtils.getCurrentUserId());
            } catch (Exception ignored) {
            }
            entry.setModule(module);
            entry.setAction(action);
            entry.setTargetType(targetType);
            entry.setTargetId(targetId);
            entry.setRequestBody(detail);
            entry.setResponseCode(200);
            entry.setCreatedAt(LocalDateTime.now());

            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest req = attrs.getRequest();
                entry.setIpAddress(resolveClientIp(req));
                String ua = req.getHeader("User-Agent");
                if (ua != null && ua.length() > 500) {
                    ua = ua.substring(0, 500);
                }
                entry.setUserAgent(ua);
            }
            operationLogMapper.insert(entry);
        } catch (Exception e) {
            log.warn("操作日志写入失败(忽略): module={}, action={}, {}", module, action, e.getMessage());
        }
    }

    private String resolveClientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return req.getRemoteAddr();
    }
}
