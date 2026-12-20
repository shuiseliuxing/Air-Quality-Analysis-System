package com.sslx.aqas.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.entity.*;
import com.sslx.aqas.mapper.*;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.AuditLogService;
import com.sslx.aqas.service.KnowledgeService;
import com.sslx.aqas.service.SystemConfigService;
import com.sslx.aqas.vo.UserInfoVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserMapper userMapper;
    private final FileUploadMapper fileUploadMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final SystemConfigMapper systemConfigMapper;
    private final AnalysisRecordMapper analysisRecordMapper;
    private final RetrievalLogMapper retrievalLogMapper;
    private final AiCallLogMapper aiCallLogMapper;
    private final PasswordEncoder passwordEncoder;
    private final KnowledgeService knowledgeService;
    private final AuditLogService auditLogService;
    private final SystemConfigService systemConfigService;
    private final ThreadPoolTaskExecutor knowledgeVectorExecutor;

    @Value("${file.upload-dir:uploads}")
    private String uploadDir;

    @GetMapping("/dashboard")
    public Result<Map<String, Object>> dashboard() {
        Long userId = SecurityUtils.getCurrentUserId();
        User user = userMapper.selectById(userId);

        long userCount = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "USER"));
        long analysisCount = analysisRecordMapper.selectCount(null);
        long todayAnalysis = analysisRecordMapper.selectCount(
                new LambdaQueryWrapper<AnalysisRecord>().ge(AnalysisRecord::getCreatedAt, LocalDateTime.now().toLocalDate().atStartOfDay()));
        long knowledgeCount = knowledgeBaseMapper.selectCount(null);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("username", user != null ? user.getUsername() : "");
        data.put("role", user != null ? user.getRole() : "");
        data.put("userCount", userCount);
        data.put("analysisCount", analysisCount);
        data.put("todayAnalysis", todayAnalysis);
        data.put("knowledgeCount", knowledgeCount);
        return Result.success(data);
    }

    @GetMapping("/users")
    public Result<Map<String, Object>> getUserList(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String keyword) {
        Page<User> pageObj = new Page<>(page, size);
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.like(User::getUsername, keyword).or().like(User::getCity, keyword);
        }
        wrapper.orderByAsc(User::getId);
        Page<User> userPage = userMapper.selectPage(pageObj, wrapper);

        List<UserInfoVO> voList = userPage.getRecords().stream().map(this::convertToUserInfoVO).collect(Collectors.toList());
        Map<String, Object> data = Map.of("list", voList, "total", userPage.getTotal(), "page", page, "size", size);
        return Result.success(data);
    }

    @PutMapping("/users/{id}/status")
    public Result<?> updateUserStatus(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        User user = userMapper.selectById(id);
        if (user == null) return Result.fail(ResultCode.USER_NOT_FOUND);
        Integer status = body.get("status");
        if (status == null || (status != 0 && status != 1)) return Result.fail(ResultCode.BAD_REQUEST, "状态值无效");
        if (id.equals(SecurityUtils.getCurrentUserId()) && status == 0) {
            return Result.fail(ResultCode.BAD_REQUEST, "不能禁用当前登录的账号");
        }
        user.setStatus(status);
        userMapper.updateById(user);
        return Result.success("用户状态更新成功");
    }

    @PostMapping("/users/{id}/reset-password")
    public Result<?> resetPassword(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        User user = userMapper.selectById(id);
        if (user == null) return Result.fail(ResultCode.USER_NOT_FOUND);
        String password = body != null ? body.get("password") : null;
        if (password == null || password.isBlank()) {
            password = "123456";
        } else if (password.length() < 6 || password.length() > 30) {
            return Result.fail(ResultCode.BAD_REQUEST, "密码长度需为 6-30 位");
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        userMapper.updatePassword(id, user.getPasswordHash());
        return Result.success("密码已重置为: " + password);
    }

    @DeleteMapping("/users/{id}")
    public Result<?> deleteUser(@PathVariable Long id) {
        if (id.equals(SecurityUtils.getCurrentUserId())) {
            return Result.fail(ResultCode.BAD_REQUEST, "不能删除当前登录的账号");
        }
        User user = userMapper.selectById(id);
        if (user == null) return Result.fail(ResultCode.USER_NOT_FOUND);
        if (!"USER".equals(user.getRole())) {
            return Result.fail(ResultCode.BAD_REQUEST, "只能删除普通用户，不能删除管理员或内置账号");
        }
        // 数据库级联只清数据行，磁盘上的上传文件要先显式删除
        List<FileUpload> files = fileUploadMapper.selectList(
                new LambdaQueryWrapper<FileUpload>().eq(FileUpload::getUserId, id));
        for (FileUpload f : files) {
            try { Files.deleteIfExists(Paths.get(f.getStoredPath())); } catch (IOException ignored) {}
        }
        userMapper.deleteById(id);
        return Result.success("用户已删除");
    }

    @GetMapping("/knowledge")
    public Result<Map<String, Object>> getKnowledgeList(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Boolean enabled) {
        Page<KnowledgeBase> pageObj = new Page<>(page, size);
        LambdaQueryWrapper<KnowledgeBase> wrapper = new LambdaQueryWrapper<>();
        if (category != null && !category.isEmpty()) {
            wrapper.eq(KnowledgeBase::getCategory, category);
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(KnowledgeBase::getTitle, keyword.trim());
        }
        if (status != null) {
            wrapper.eq(KnowledgeBase::getStatus, status);
        }
        if (enabled != null) {
            wrapper.eq(KnowledgeBase::getEnabled, enabled);
        }
        wrapper.orderByDesc(KnowledgeBase::getCreatedAt);
        Page<KnowledgeBase> kbPage = knowledgeBaseMapper.selectPage(pageObj, wrapper);
        Map<String, Object> data = Map.of("list", kbPage.getRecords(), "total", kbPage.getTotal(), "page", page, "size", size);
        return Result.success(data);
    }

    @PostMapping("/knowledge")
    public Result<?> uploadKnowledge(
            @RequestParam("file") MultipartFile file,
            @RequestParam String title,
            @RequestParam(required = false) String category) {
        if (file.isEmpty()) return Result.fail(ResultCode.BAD_REQUEST, "文件不能为空");

        String originalName = file.getOriginalFilename();
        String ext = originalName != null ? originalName.substring(originalName.lastIndexOf(".") + 1).toLowerCase() : "";
        if (!List.of("pdf", "docx", "doc", "txt", "md").contains(ext)) {
            return Result.fail(ResultCode.BAD_REQUEST, "仅支持pdf、docx、doc、txt、md格式");
        }

        try {
            // transferTo 收到相对路径时会解析到 Tomcat 的 work 目录，必须转成绝对路径
            Path dirPath = Paths.get(uploadDir, "knowledge").toAbsolutePath();
            if (!Files.exists(dirPath)) Files.createDirectories(dirPath);
            String storedName = UUID.randomUUID() + "." + ext;
            Path filePath = dirPath.resolve(storedName);
            file.transferTo(filePath.toFile());

            KnowledgeBase kb = new KnowledgeBase();
            kb.setTitle(title);
            kb.setCategory(category);
            kb.setFilePath(filePath.toString());
            kb.setFileType(ext);
            kb.setChunkCount(0);
            kb.setStatus(0);
            kb.setEnabled(true);
            kb.setCreatedBy(SecurityUtils.getCurrentUserId());
            kb.setCreatedAt(LocalDateTime.now());
            kb.setUpdatedAt(LocalDateTime.now());
            knowledgeBaseMapper.insert(kb);
            submitVectorize(kb.getId());

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("title", title);
            detail.put("category", category != null ? category : "");
            detail.put("fileType", ext);
            auditLogService.record("knowledge", "upload_knowledge", "knowledge_base", kb.getId(), detail);

            return Result.success(kb);
        } catch (IOException e) {
            return Result.fail(ResultCode.INTERNAL_ERROR, "文件上传失败: " + e.getMessage());
        }
    }

    @PutMapping("/knowledge/{id}")
    public Result<?> updateKnowledge(@PathVariable Long id, @RequestBody Map<String, String> body) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        if (kb == null) return Result.fail(ResultCode.NOT_FOUND, "知识库文档不存在");
        String title = body.get("title");
        String category = body.get("category");
        if (title == null || title.isBlank()) {
            return Result.fail(ResultCode.BAD_REQUEST, "标题不能为空");
        }
        String trimmedTitle = title.trim();
        String nextCategory = category != null && !category.isBlank() ? category.trim() : kb.getCategory();

        KnowledgeBase patch = new KnowledgeBase();
        patch.setId(id);
        patch.setTitle(trimmedTitle);
        patch.setCategory(nextCategory);
        patch.setUpdatedAt(LocalDateTime.now());
        knowledgeBaseMapper.updateById(patch);
        knowledgeService.updateVectorMetadata(id, trimmedTitle, nextCategory);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("oldTitle", kb.getTitle());
        detail.put("title", trimmedTitle);
        detail.put("category", nextCategory != null ? nextCategory : "");
        auditLogService.record("knowledge", "update_knowledge", "knowledge_base", id, detail);
        return Result.success("文档信息更新成功");
    }

    @PutMapping("/knowledge/{id}/enabled")
    public Result<?> toggleKnowledgeEnabled(@PathVariable Long id, @RequestBody Map<String, Boolean> body) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        if (kb == null) return Result.fail(ResultCode.NOT_FOUND, "知识库文档不存在");
        Boolean enabled = body.get("enabled");
        if (enabled == null) {
            return Result.fail(ResultCode.BAD_REQUEST, "enabled 参数不能为空");
        }
        KnowledgeBase patch = new KnowledgeBase();
        patch.setId(id);
        patch.setEnabled(enabled);
        patch.setUpdatedAt(LocalDateTime.now());
        knowledgeBaseMapper.updateById(patch);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("title", kb.getTitle());
        detail.put("enabled", enabled);
        auditLogService.record("knowledge", enabled ? "enable_knowledge" : "disable_knowledge",
                "knowledge_base", id, detail);
        return Result.success(enabled ? "文档已上架，将参与知识库检索" : "文档已下架，暂不参与检索");
    }

    @GetMapping("/knowledge/{id}/chunks")
    public Result<Map<String, Object>> getKnowledgeChunks(@PathVariable Long id) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        if (kb == null) return Result.fail(ResultCode.NOT_FOUND, "知识库文档不存在");
        List<KnowledgeService.ChunkDetail> chunks = knowledgeService.getChunks(id);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("knowledge", kb);
        data.put("chunks", chunks);
        data.put("total", chunks.size());
        return Result.success(data);
    }

    @PostMapping("/knowledge/search-test")
    public Result<Map<String, Object>> searchTest(@RequestBody Map<String, Object> body) {
        String query = body.get("query") != null ? body.get("query").toString().trim() : "";
        if (query.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "请输入测试问题");
        }
        Integer topK = body.get("topK") instanceof Number n ? n.intValue() : null;
        Double threshold = body.get("threshold") instanceof Number n ? n.doubleValue() : null;
        boolean includeDisabled = Boolean.TRUE.equals(body.get("includeDisabled"));

        int effectiveTopK = topK != null ? Math.max(1, Math.min(topK, 20))
                : systemConfigService.getInt("retrieval.top.k", 5);
        double defaultThreshold = 0.4;
        try {
            String t = systemConfigService.getString("retrieval.threshold", "0.4");
            if (t != null) defaultThreshold = Double.parseDouble(t.trim());
        } catch (Exception ignored) {
        }
        double effectiveThreshold = threshold != null ? Math.max(0.0, Math.min(threshold, 1.0)) : defaultThreshold;

        long start = System.currentTimeMillis();
        List<KnowledgeService.SearchHit> hits = knowledgeService.searchTest(query, effectiveTopK, effectiveThreshold, includeDisabled);
        long elapsedMs = System.currentTimeMillis() - start;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("query", query);
        data.put("topK", effectiveTopK);
        data.put("threshold", effectiveThreshold);
        data.put("includeDisabled", includeDisabled);
        data.put("elapsedMs", elapsedMs);
        data.put("hits", hits);
        return Result.success(data);
    }

    @PostMapping("/knowledge/{id}/revectorize")
    public Result<?> revectorize(@PathVariable Long id) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        if (kb == null) return Result.fail(ResultCode.NOT_FOUND, "知识库文档不存在");
        if (kb.getFilePath() == null || !Files.exists(Paths.get(kb.getFilePath()))) {
            return Result.fail(ResultCode.BAD_REQUEST, "原始文件已丢失，无法重新向量化");
        }

        KnowledgeBase reset = new KnowledgeBase();
        reset.setId(id);
        reset.setStatus(0);
        reset.setUpdatedAt(LocalDateTime.now());
        knowledgeBaseMapper.updateById(reset);
        submitVectorize(id);

        auditLogService.record("knowledge", "revectorize_knowledge", "knowledge_base", id,
                Map.of("title", kb.getTitle()));
        return Result.success("已提交重新向量化");
    }

    @DeleteMapping("/knowledge/{id}")
    public Result<?> deleteKnowledge(@PathVariable Long id) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        if (kb == null) return Result.fail(ResultCode.NOT_FOUND, "知识库文档不存在");
        // 向量存在 Spring AI 的 vector_store 里，没有外键级联，必须显式清理
        knowledgeService.deleteVectors(id);
        if (kb.getFilePath() != null) {
            try { Files.deleteIfExists(Paths.get(kb.getFilePath())); } catch (IOException ignored) {}
        }
        knowledgeBaseMapper.deleteById(id);
        auditLogService.record("knowledge", "delete_knowledge", "knowledge_base", id,
                Map.of("title", kb.getTitle(), "category", kb.getCategory() != null ? kb.getCategory() : ""));
        return Result.success("删除成功");
    }

    /**
     * 向量化是长任务（大 PDF 要抽正文、切块、分批调百炼），交给独立线程池异步跑，
     * 上传接口立刻返回 status=0，前端轮询列表看进度。
     * 队列满时直接把这条记录标成失败，管理员可以在列表里点"重新向量化"。
     */
    private void submitVectorize(Long knowledgeId) {
        try {
            knowledgeVectorExecutor.execute(() -> knowledgeService.vectorize(knowledgeId));
        } catch (TaskRejectedException e) {
            KnowledgeBase rejected = new KnowledgeBase();
            rejected.setId(knowledgeId);
            rejected.setStatus(2);
            rejected.setErrorMessage("向量化任务队列已满，请稍后重试");
            knowledgeBaseMapper.updateById(rejected);
        }
    }

    @GetMapping("/stats")
    public Result<Map<String, Object>> getStatistics() {
        long userCount = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getRole, "USER"));
        long analysisCount = analysisRecordMapper.selectCount(null);
        long knowledgeCount = knowledgeBaseMapper.selectCount(null);

        List<Map<String, Object>> userGrowth = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDateTime date = LocalDateTime.now().minusDays(i);
            long count = userMapper.selectCount(
                    new LambdaQueryWrapper<User>().le(User::getCreatedAt, date.toLocalDate().atTime(23, 59, 59)));
            userGrowth.add(Map.of("date", date.toLocalDate().toString(), "count", count));
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("userCount", userCount);
        stats.put("analysisCount", analysisCount);
        stats.put("knowledgeCount", knowledgeCount);
        stats.put("userGrowth", userGrowth);
        return Result.success(stats);
    }

    @GetMapping("/stats/trends")
    public Result<Map<String, Object>> getTrends(@RequestParam(defaultValue = "30") Integer days) {
        int n = Math.max(1, Math.min(days == null ? 30 : days, 90));
        LocalDate start = LocalDate.now().minusDays(n - 1L);
        LocalDateTime startTime = start.atStartOfDay();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("analysisTrend", fillDaily(analysisRecordMapper.countDaily(startTime), start, n, "count"));
        data.put("retrievalTrend", fillDaily(retrievalLogMapper.countDaily(startTime), start, n, "count"));
        data.put("retrievalRanking", retrievalLogMapper.topKnowledge(startTime, 10));
        data.put("tokenTrend", fillDaily(aiCallLogMapper.sumTokensDaily(startTime), start, n,
                "totalTokens", "promptTokens", "completionTokens"));
        return Result.success(data);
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

    @GetMapping("/config")
    public Result<List<SystemConfig>> getConfigList(@RequestParam(required = false) String group) {
        LambdaQueryWrapper<SystemConfig> wrapper = new LambdaQueryWrapper<>();
        if (group != null && !group.isEmpty()) wrapper.eq(SystemConfig::getConfigGroup, group);
        wrapper.orderByAsc(SystemConfig::getConfigGroup, SystemConfig::getConfigKey);
        return Result.success(systemConfigMapper.selectList(wrapper));
    }

    @PutMapping("/config")
    public Result<?> updateConfig(@RequestBody List<Map<String, String>> configs) {
        for (Map<String, String> item : configs) {
            String key = item.get("configKey");
            String value = item.get("configValue");
            if (key == null) continue;
            LambdaQueryWrapper<SystemConfig> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(SystemConfig::getConfigKey, key);
            SystemConfig config = systemConfigMapper.selectOne(wrapper);
            if (config != null) {
                config.setConfigValue(value);
                config.setUpdatedAt(LocalDateTime.now());
                systemConfigMapper.updateById(config);
            }
        }
        return Result.success("配置更新成功");
    }

    private UserInfoVO convertToUserInfoVO(User user) {
        UserInfoVO vo = new UserInfoVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setRole(user.getRole());
        vo.setStatus(user.getStatus());
        vo.setCity(user.getCity());
        vo.setCreatedAt(user.getCreatedAt());
        vo.setLastLoginAt(user.getLastLoginAt());
        return vo;
    }
}
