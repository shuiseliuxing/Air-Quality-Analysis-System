package com.sslx.aqas.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.entity.AnalysisRecord;
import com.sslx.aqas.entity.KnowledgeBase;
import com.sslx.aqas.entity.OperationLog;
import com.sslx.aqas.entity.User;
import com.sslx.aqas.entity.WarningReport;
import com.sslx.aqas.mapper.AnalysisRecordMapper;
import com.sslx.aqas.mapper.KnowledgeBaseMapper;
import com.sslx.aqas.mapper.OperationLogMapper;
import com.sslx.aqas.mapper.RetrievalLogMapper;
import com.sslx.aqas.mapper.UserMapper;
import com.sslx.aqas.mapper.WarningReportMapper;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 审核端工作台接口（ADMIN 与 REVIEWER 均可访问）：
 * 1. 审核概览（待办指标 + 知识库检索趋势/排行/零命中）
 * 2. AI 融合预警报告复核
 * 3. AI 数据分析记录复核
 * 4. 审核操作日志查询
 */
@RestController
@RequestMapping("/api/review")
@RequiredArgsConstructor
public class ReviewController {

    private static final Set<String> VALID_REVIEW_STATUS = Set.of("pending", "approved", "flagged");

    private final WarningReportMapper warningReportMapper;
    private final AnalysisRecordMapper analysisRecordMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final RetrievalLogMapper retrievalLogMapper;
    private final OperationLogMapper operationLogMapper;
    private final UserMapper userMapper;
    private final AuditLogService auditLogService;

    @GetMapping("/overview")
    public Result<Map<String, Object>> overview(@RequestParam(defaultValue = "30") Integer days) {
        int n = Math.max(1, Math.min(days == null ? 30 : days, 90));
        LocalDate start = LocalDate.now().minusDays(n - 1L);
        LocalDateTime startTime = start.atStartOfDay();
        Long currentUserId = SecurityUtils.getCurrentUserId();

        long pendingReports = warningReportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getStatus, "done")
                .eq(WarningReport::getReviewStatus, "pending"));
        long approvedReports = warningReportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getStatus, "done")
                .eq(WarningReport::getReviewStatus, "approved"));
        long flaggedReports = warningReportMapper.selectCount(new LambdaQueryWrapper<WarningReport>()
                .eq(WarningReport::getStatus, "done")
                .eq(WarningReport::getReviewStatus, "flagged"));

        long pendingHighRiskAnalyses = analysisRecordMapper.selectCount(new LambdaQueryWrapper<AnalysisRecord>()
                .in(AnalysisRecord::getHealthRiskLevel, List.of("high", "very_high"))
                .eq(AnalysisRecord::getReviewStatus, "pending"));
        long pendingAnalyses = analysisRecordMapper.selectCount(new LambdaQueryWrapper<AnalysisRecord>()
                .eq(AnalysisRecord::getReviewStatus, "pending"));
        long approvedAnalyses = analysisRecordMapper.selectCount(new LambdaQueryWrapper<AnalysisRecord>()
                .eq(AnalysisRecord::getReviewStatus, "approved"));
        long flaggedAnalyses = analysisRecordMapper.selectCount(new LambdaQueryWrapper<AnalysisRecord>()
                .eq(AnalysisRecord::getReviewStatus, "flagged"));

        long totalKnowledge = knowledgeBaseMapper.selectCount(null);
        long enabledKnowledge = knowledgeBaseMapper.selectCount(new LambdaQueryWrapper<KnowledgeBase>()
                .eq(KnowledgeBase::getEnabled, true));
        long failedKnowledge = knowledgeBaseMapper.selectCount(new LambdaQueryWrapper<KnowledgeBase>()
                .eq(KnowledgeBase::getStatus, 2));

        long myReviewCount = operationLogMapper.selectCount(new LambdaQueryWrapper<OperationLog>()
                .eq(OperationLog::getUserId, currentUserId));

        long totalRetrievalCount = retrievalLogMapper.countTotal(startTime);
        long zeroHitCount = retrievalLogMapper.countZeroHits(startTime);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("pendingReports", pendingReports);
        data.put("approvedReports", approvedReports);
        data.put("flaggedReports", flaggedReports);
        data.put("pendingHighRiskAnalyses", pendingHighRiskAnalyses);
        data.put("pendingAnalyses", pendingAnalyses);
        data.put("approvedAnalyses", approvedAnalyses);
        data.put("flaggedAnalyses", flaggedAnalyses);
        data.put("approvedTotal", approvedReports + approvedAnalyses);
        data.put("flaggedTotal", flaggedReports + flaggedAnalyses);
        data.put("totalKnowledge", totalKnowledge);
        data.put("enabledKnowledge", enabledKnowledge);
        data.put("failedKnowledge", failedKnowledge);
        data.put("myReviewCount", myReviewCount);
        data.put("totalRetrievalCount", totalRetrievalCount);
        data.put("zeroHitCount", zeroHitCount);
        data.put("retrievalTrend", fillDaily(retrievalLogMapper.countDaily(startTime), start, n, "count"));
        data.put("retrievalRanking", retrievalLogMapper.topKnowledge(startTime, 10));
        return Result.success(data);
    }

    @GetMapping("/reports")
    public Result<Map<String, Object>> listReports(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) String triggerSource,
            @RequestParam(required = false) String keyword) {
        LambdaQueryWrapper<WarningReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WarningReport::getStatus, "done");
        if (reviewStatus != null && !reviewStatus.isBlank()) {
            wrapper.eq(WarningReport::getReviewStatus, reviewStatus.trim());
        }
        if (triggerSource != null && !triggerSource.isBlank()) {
            wrapper.eq(WarningReport::getTriggerSource, triggerSource.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            List<Long> matchedUserIds = findUserIdsByKeyword(kw);
            wrapper.and(w -> {
                w.like(WarningReport::getTitle, kw);
                if (!matchedUserIds.isEmpty()) {
                    w.or().in(WarningReport::getUserId, matchedUserIds);
                }
            });
        }
        wrapper.orderByDesc(WarningReport::getCreatedAt);

        Page<WarningReport> pageResult = warningReportMapper.selectPage(new Page<>(page, size), wrapper);
        List<WarningReport> records = pageResult.getRecords();
        Map<Long, User> userMap = loadUserMap(records.stream()
                .flatMap(r -> Arrays.stream(new Long[]{r.getUserId(), r.getReviewedBy()}))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        List<Map<String, Object>> list = new ArrayList<>(records.size());
        for (WarningReport r : records) {
            User owner = userMap.get(r.getUserId());
            User reviewer = r.getReviewedBy() != null ? userMap.get(r.getReviewedBy()) : null;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("userId", r.getUserId());
            item.put("username", owner != null ? owner.getUsername() : "未知用户");
            item.put("city", owner != null ? owner.getCity() : null);
            item.put("title", r.getTitle());
            item.put("triggerSource", r.getTriggerSource());
            item.put("tokensConsumed", r.getTokensConsumed());
            item.put("reviewStatus", r.getReviewStatus() != null ? r.getReviewStatus() : "pending");
            item.put("reviewNote", r.getReviewNote());
            item.put("reviewedBy", r.getReviewedBy());
            item.put("reviewerName", reviewer != null ? reviewer.getUsername() : null);
            item.put("reviewedAt", r.getReviewedAt());
            item.put("createdAt", r.getCreatedAt());
            list.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", pageResult.getTotal());
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    @GetMapping("/reports/{id}")
    public Result<Map<String, Object>> getReportDetail(@PathVariable Long id) {
        WarningReport report = warningReportMapper.selectById(id);
        if (report == null) {
            return Result.fail(ResultCode.NOT_FOUND, "预警报告不存在");
        }
        User owner = report.getUserId() != null ? userMapper.selectById(report.getUserId()) : null;
        User reviewer = report.getReviewedBy() != null ? userMapper.selectById(report.getReviewedBy()) : null;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("report", report);
        data.put("userProfile", buildUserProfileSummary(owner));
        data.put("reviewerName", reviewer != null ? reviewer.getUsername() : null);
        return Result.success(data);
    }

    @PutMapping("/reports/{id}")
    public Result<?> reviewReport(@PathVariable Long id, @RequestBody Map<String, String> body) {
        WarningReport report = warningReportMapper.selectById(id);
        if (report == null) {
            return Result.fail(ResultCode.NOT_FOUND, "预警报告不存在");
        }
        String reviewStatus = body.get("reviewStatus");
        if (reviewStatus == null || !VALID_REVIEW_STATUS.contains(reviewStatus)) {
            return Result.fail(ResultCode.BAD_REQUEST, "复核状态无效（仅支持 pending/approved/flagged）");
        }
        String note = body.get("reviewNote") != null ? body.get("reviewNote").trim() : "";
        if ("flagged".equals(reviewStatus) && note.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "标记存在偏差时请填写复核批注说明原因");
        }

        Long reviewerId = SecurityUtils.getCurrentUserId();
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<WarningReport> update = new LambdaUpdateWrapper<WarningReport>()
                .eq(WarningReport::getId, id)
                .set(WarningReport::getReviewStatus, reviewStatus)
                .set(WarningReport::getReviewNote, note.isEmpty() ? null : note)
                .set(WarningReport::getReviewedBy, "pending".equals(reviewStatus) ? null : reviewerId)
                .set(WarningReport::getReviewedAt, "pending".equals(reviewStatus) ? null : now);
        warningReportMapper.update(null, update);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("title", report.getTitle());
        detail.put("reviewStatus", reviewStatus);
        if (!note.isEmpty()) {
            detail.put("reviewNote", note);
        }
        auditLogService.record("analysis", "review_report", "warning_report", id, detail);
        return Result.success("复核结论已保存");
    }

    @GetMapping("/analyses")
    public Result<Map<String, Object>> listAnalyses(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) Boolean highRiskOnly,
            @RequestParam(required = false) String keyword) {
        LambdaQueryWrapper<AnalysisRecord> wrapper = new LambdaQueryWrapper<>();
        if (reviewStatus != null && !reviewStatus.isBlank()) {
            wrapper.eq(AnalysisRecord::getReviewStatus, reviewStatus.trim());
        }
        if (Boolean.TRUE.equals(highRiskOnly)) {
            wrapper.in(AnalysisRecord::getHealthRiskLevel, List.of("high", "very_high"));
        } else if (riskLevel != null && !riskLevel.isBlank()) {
            wrapper.eq(AnalysisRecord::getHealthRiskLevel, riskLevel.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            List<Long> matchedUserIds = findUserIdsByKeyword(keyword.trim());
            if (matchedUserIds.isEmpty()) {
                return Result.success(Map.of("list", List.of(), "total", 0L, "page", page, "size", size));
            }
            wrapper.in(AnalysisRecord::getUserId, matchedUserIds);
        }
        wrapper.orderByDesc(AnalysisRecord::getCreatedAt);

        Page<AnalysisRecord> pageResult = analysisRecordMapper.selectPage(new Page<>(page, size), wrapper);
        List<AnalysisRecord> records = pageResult.getRecords();
        Map<Long, User> userMap = loadUserMap(records.stream()
                .flatMap(r -> Arrays.stream(new Long[]{r.getUserId(), r.getReviewedBy()}))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        List<Map<String, Object>> list = new ArrayList<>(records.size());
        for (AnalysisRecord r : records) {
            User owner = userMap.get(r.getUserId());
            User reviewer = r.getReviewedBy() != null ? userMap.get(r.getReviewedBy()) : null;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("userId", r.getUserId());
            item.put("username", owner != null ? owner.getUsername() : "未知用户");
            item.put("city", owner != null ? owner.getCity() : null);
            item.put("sourceType", r.getSourceType());
            item.put("overallAqi", r.getOverallAqi());
            item.put("indoorAqi", r.getIndoorAqi());
            item.put("outdoorAqi", r.getOutdoorAqi());
            item.put("healthRiskLevel", r.getHealthRiskLevel());
            item.put("modelUsed", r.getModelUsed());
            item.put("reviewStatus", r.getReviewStatus() != null ? r.getReviewStatus() : "pending");
            item.put("reviewNote", r.getReviewNote());
            item.put("reviewedBy", r.getReviewedBy());
            item.put("reviewerName", reviewer != null ? reviewer.getUsername() : null);
            item.put("reviewedAt", r.getReviewedAt());
            item.put("createdAt", r.getCreatedAt());
            list.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", pageResult.getTotal());
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    @GetMapping("/analyses/{id}")
    public Result<Map<String, Object>> getAnalysisDetail(@PathVariable Long id) {
        AnalysisRecord record = analysisRecordMapper.selectById(id);
        if (record == null) {
            return Result.fail(ResultCode.NOT_FOUND, "分析记录不存在");
        }
        User owner = record.getUserId() != null ? userMapper.selectById(record.getUserId()) : null;
        User reviewer = record.getReviewedBy() != null ? userMapper.selectById(record.getReviewedBy()) : null;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("record", record);
        data.put("userProfile", buildUserProfileSummary(owner));
        data.put("reviewerName", reviewer != null ? reviewer.getUsername() : null);
        return Result.success(data);
    }

    @PutMapping("/analyses/{id}")
    public Result<?> reviewAnalysis(@PathVariable Long id, @RequestBody Map<String, String> body) {
        AnalysisRecord record = analysisRecordMapper.selectById(id);
        if (record == null) {
            return Result.fail(ResultCode.NOT_FOUND, "分析记录不存在");
        }
        String reviewStatus = body.get("reviewStatus");
        if (reviewStatus == null || !VALID_REVIEW_STATUS.contains(reviewStatus)) {
            return Result.fail(ResultCode.BAD_REQUEST, "复核状态无效（仅支持 pending/approved/flagged）");
        }
        String note = body.get("reviewNote") != null ? body.get("reviewNote").trim() : "";
        if ("flagged".equals(reviewStatus) && note.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "标记存在偏差时请填写复核批注说明原因");
        }

        Long reviewerId = SecurityUtils.getCurrentUserId();
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<AnalysisRecord> update = new LambdaUpdateWrapper<AnalysisRecord>()
                .eq(AnalysisRecord::getId, id)
                .set(AnalysisRecord::getReviewStatus, reviewStatus)
                .set(AnalysisRecord::getReviewNote, note.isEmpty() ? null : note)
                .set(AnalysisRecord::getReviewedBy, "pending".equals(reviewStatus) ? null : reviewerId)
                .set(AnalysisRecord::getReviewedAt, "pending".equals(reviewStatus) ? null : now);
        analysisRecordMapper.update(null, update);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("overallAqi", record.getOverallAqi());
        detail.put("healthRiskLevel", record.getHealthRiskLevel());
        detail.put("reviewStatus", reviewStatus);
        if (!note.isEmpty()) {
            detail.put("reviewNote", note);
        }
        auditLogService.record("analysis", "review_analysis", "analysis_record", id, detail);
        return Result.success("复核结论已保存");
    }

    @GetMapping("/logs")
    public Result<Map<String, Object>> listLogs(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "15") Integer size,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String action,
            @RequestParam(defaultValue = "false") Boolean onlyMine) {
        LambdaQueryWrapper<OperationLog> wrapper = new LambdaQueryWrapper<>();
        if (Boolean.TRUE.equals(onlyMine)) {
            wrapper.eq(OperationLog::getUserId, SecurityUtils.getCurrentUserId());
        }
        if (module != null && !module.isBlank()) {
            wrapper.eq(OperationLog::getModule, module.trim());
        }
        if (action != null && !action.isBlank()) {
            wrapper.eq(OperationLog::getAction, action.trim());
        }
        wrapper.orderByDesc(OperationLog::getCreatedAt);

        Page<OperationLog> pageResult = operationLogMapper.selectPage(new Page<>(page, size), wrapper);
        List<OperationLog> records = pageResult.getRecords();
        Map<Long, User> userMap = loadUserMap(records.stream()
                .map(OperationLog::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        List<Map<String, Object>> list = new ArrayList<>(records.size());
        for (OperationLog op : records) {
            User actor = op.getUserId() != null ? userMap.get(op.getUserId()) : null;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", op.getId());
            item.put("userId", op.getUserId());
            item.put("username", actor != null ? actor.getUsername() : "系统");
            item.put("userRole", actor != null ? actor.getRole() : null);
            item.put("module", op.getModule());
            item.put("action", op.getAction());
            item.put("targetType", op.getTargetType());
            item.put("targetId", op.getTargetId());
            item.put("detail", op.getRequestBody());
            item.put("ipAddress", op.getIpAddress());
            item.put("createdAt", op.getCreatedAt());
            list.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", pageResult.getTotal());
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    private List<Long> findUserIdsByKeyword(String keyword) {
        return userMapper.selectList(new LambdaQueryWrapper<User>()
                        .select(User::getId)
                        .like(User::getUsername, keyword)
                        .or()
                        .like(User::getCity, keyword))
                .stream()
                .map(User::getId)
                .toList();
    }

    private Map<Long, User> loadUserMap(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> map = new HashMap<>();
        for (User u : userMapper.selectBatchIds(ids)) {
            map.put(u.getId(), u);
        }
        return map;
    }

    private Map<String, Object> buildUserProfileSummary(User user) {
        Map<String, Object> profile = new LinkedHashMap<>();
        if (user == null) {
            return profile;
        }
        profile.put("username", user.getUsername());
        profile.put("city", user.getCity());
        profile.put("environmentType", user.getEnvironmentType());
        profile.put("roomArea", user.getRoomArea());
        profile.put("ventilation", user.getVentilation());
        profile.put("sensitivePeople", user.getSensitivePeople());
        profile.put("healthFocus", user.getHealthFocus());
        return profile;
    }

    private List<Map<String, Object>> fillDaily(List<Map<String, Object>> rows, LocalDate start, int days, String... valueKeys) {
        Map<String, Map<String, Object>> byDate = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object d = row.get("date");
            if (d != null) byDate.put(d.toString(), row);
        }
        List<Map<String, Object>> out = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            String key = start.plusDays(i).toString();
            Map<String, Object> src = byDate.get(key);
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", key);
            for (String vk : valueKeys) {
                Object v = src != null ? src.get(vk) : null;
                point.put(vk, v != null ? v : 0);
            }
            out.add(point);
        }
        return out;
    }
}
