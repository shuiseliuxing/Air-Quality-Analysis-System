package com.sslx.aqas.controller;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/report")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @PostMapping("/generate")
    public Result<?> generate() {
        return reportService.generateManual(SecurityUtils.getCurrentUserId());
    }

    @GetMapping("/subscription")
    public Result<?> getSubscription() {
        return reportService.getSubscription(SecurityUtils.getCurrentUserId());
    }

    @PutMapping("/subscription")
    public Result<?> updateSubscription(@RequestBody Map<String, Boolean> body) {
        Boolean subscribed = body.get("subscribed");
        if (subscribed == null) {
            return Result.fail("subscribed 不能为空");
        }
        return reportService.updateSubscription(SecurityUtils.getCurrentUserId(), subscribed);
    }

    @GetMapping("/reports")
    public Result<?> listReports(@RequestParam(defaultValue = "1") Integer page,
                                 @RequestParam(defaultValue = "10") Integer size) {
        return reportService.listReports(SecurityUtils.getCurrentUserId(), page, size);
    }

    @GetMapping("/reports/{id}")
    public Result<?> getReport(@PathVariable Long id) {
        return reportService.getReport(SecurityUtils.getCurrentUserId(), id);
    }

    @GetMapping("/unread-count")
    public Result<?> unreadCount() {
        return reportService.unreadCount(SecurityUtils.getCurrentUserId());
    }

    @PutMapping("/reports/{id}/read")
    public Result<?> markRead(@PathVariable Long id) {
        return reportService.markRead(SecurityUtils.getCurrentUserId(), id);
    }

    @PutMapping("/reports/read-all")
    public Result<?> markAllRead() {
        return reportService.markAllRead(SecurityUtils.getCurrentUserId());
    }

    @DeleteMapping("/reports/{id}")
    public Result<?> deleteReport(@PathVariable Long id) {
        return reportService.deleteReport(SecurityUtils.getCurrentUserId(), id);
    }

    @DeleteMapping("/reports/batch")
    public Result<?> deleteReportsBatch(@RequestBody List<Long> ids) {
        return reportService.deleteReportsBatch(SecurityUtils.getCurrentUserId(), ids);
    }
}