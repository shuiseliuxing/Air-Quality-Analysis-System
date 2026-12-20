package com.sslx.aqas.scheduler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.entity.WarningReport;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.mapper.WarningReportMapper;
import com.sslx.aqas.service.ReportService;
import com.sslx.aqas.service.SystemConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 在线定时融合报告：扫描近 10 分钟有心跳的已订阅正常用户，双间隔闸（report.auto-interval-minutes，默认 60）：
 * 1. 距上一份 auto 尝试（任意状态）不足间隔 → 跳过，保留自动节奏与失败冷却，避免 AI 故障时重试风暴；
 * 2. 距上一份成功报告（done，任意触发源）不足间隔 → 跳过，登录/手动生成后一小时内不重复推送。
 * generating 行互斥防并发重复生成，配额双闸兜底消耗。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportScheduler {

    private final UserMapper userMapper;
    private final WarningReportMapper reportMapper;
    private final ReportService reportService;
    private final SystemConfigService configService;

    @Scheduled(fixedDelayString = "${report.scan-interval-ms:300000}",
            initialDelayString = "${report.scan-initial-delay-ms:60000}")
    public void scanOnlineUsers() {
        List<User> onlineUsers = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getStatus, 1)
                .ge(User::getLastActiveAt, LocalDateTime.now().minusMinutes(10))
                .eq(User::getReportSubscription, true));
        if (onlineUsers.isEmpty()) {
            return;
        }
        int intervalMinutes = configService.getInt("report.auto-interval-minutes", 60);
        for (User user : onlineUsers) {
            try {
                maybeGenerateAuto(user.getId(), intervalMinutes);
            } catch (Exception e) {
                log.warn("在线自动报告检查失败 userId={}: {}", user.getId(), e.getMessage());
            }
        }
    }

    private void maybeGenerateAuto(Long userId, int intervalMinutes) {
        Long generating = reportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getUserId, userId)
                .eq(WarningReport::getStatus, "generating"));
        if (generating != null && generating > 0) {
            return;
        }
        WarningReport latestAuto = reportMapper.selectOne(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getUserId, userId)
                .eq(WarningReport::getTriggerSource, "auto")
                .orderByDesc(WarningReport::getCreatedAt)
                .last("LIMIT 1"));
        if (latestAuto != null
                && latestAuto.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(intervalMinutes))) {
            return;
        }
        // 登录/手动报告同样推迟自动节奏：任意来源的成功报告一小时内不重复推送
        WarningReport latestDone = reportMapper.selectOne(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getUserId, userId)
                .eq(WarningReport::getStatus, "done")
                .orderByDesc(WarningReport::getCreatedAt)
                .last("LIMIT 1"));
        if (latestDone != null
                && latestDone.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(intervalMinutes))) {
            log.info("自动报告跳过（距上一份完成报告不足 {} 分钟）: userId={}, 上一份={}@{}",
                    intervalMinutes, userId, latestDone.getTriggerSource(), latestDone.getCreatedAt());
            return;
        }
        reportService.generateAuto(userId);
    }

    /** 重启后上一进程的生成任务已死，generating 行永远等不到结果，统一落 failed */
    @EventListener(ApplicationReadyEvent.class)
    public void sweepStaleGenerating() {
        int swept = reportMapper.update(null, new LambdaUpdateWrapper<WarningReport>()
                .set(WarningReport::getStatus, "failed")
                .set(WarningReport::getErrorMessage, "服务重启，生成中断，请重新生成")
                .eq(WarningReport::getStatus, "generating"));
        if (swept > 0) {
            log.info("重启清扫：{} 条生成中报告标记为失败", swept);
        }
    }
}