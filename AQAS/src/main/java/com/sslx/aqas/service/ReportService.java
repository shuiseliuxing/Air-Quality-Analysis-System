package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;

import java.util.List;

public interface ReportService {

    /** 手动生成：资格前置守卫 + 10 分钟限流 + 双配额，同步返回报告 id（不受订阅限制） */
    Result<?> generateManual(Long userId);

    /** 当日登录触发（订阅+资格守卫 → 日键去重 → 配额，异步 best-effort，绝不阻塞登录） */
    void onLogin(Long userId);

    /** 在线定时触发（调度器已做订阅预过滤/在线/双间隔判定，服务内再校验订阅+资格，配额拒绝静默跳过） */
    void generateAuto(Long userId);

    /** 订阅状态 + 生成资格（城市非空 OR 当日有监测数据），供报告页开关与引导渲染 */
    Result<?> getSubscription(Long userId);

    /** 更新订阅：开启需具备生成资格，关闭无条件允许 */
    Result<?> updateSubscription(Long userId, boolean subscribed);

    Result<?> listReports(Long userId, int page, int size);

    Result<?> getReport(Long userId, Long id);

    Result<?> unreadCount(Long userId);

    Result<?> markRead(Long userId, Long id);

    Result<?> markAllRead(Long userId);

    Result<?> deleteReport(Long userId, Long id);

    Result<?> deleteReportsBatch(Long userId, List<Long> ids);
}