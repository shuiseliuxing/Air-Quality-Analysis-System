package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sslx.aqas.common.ChatValidationException;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.common.StreamCancelledException;
import com.sslx.aqas.dto.ChatMessageRequest;
import com.sslx.aqas.dto.ChatSessionRequest;
import com.sslx.aqas.entity.ChatMessage;
import com.sslx.aqas.entity.ChatSession;
import com.sslx.aqas.mapper.ChatMessageMapper;
import com.sslx.aqas.mapper.ChatSessionMapper;
import com.sslx.aqas.service.AiQuotaService;
import com.sslx.aqas.service.ChatService;
import com.sslx.aqas.service.DeepSeekService;
import com.sslx.aqas.service.KnowledgeService;
import com.sslx.aqas.service.UserService;
import com.sslx.aqas.service.UserMemoryService;
import com.sslx.aqas.service.WeatherCacheService;
import com.sslx.aqas.vo.ChatMessageVO;
import com.sslx.aqas.vo.ChatSessionVO;
import com.sslx.aqas.vo.WeatherDataVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private static final long SSE_TIMEOUT_MS = 5 * 60 * 1000L;
    private static final String DEGRADE_REPLY = "抱歉，AI 服务暂时不可用，请稍后再试。";

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final DeepSeekService deepSeekService;
    private final WeatherCacheService weatherCacheService;
    private final UserService userService;
    private final KnowledgeService knowledgeService;
    private final UserMemoryService userMemoryService;
    private final AiQuotaService aiQuotaService;
    private final ThreadPoolTaskExecutor chatStreamExecutor;

    @Override
    public Result<?> createSession(Long userId, ChatSessionRequest request) {
        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle(request.getTitle() != null ? request.getTitle() : "新对话");
        session.setCreatedAt(LocalDateTime.now());
        session.setUpdatedAt(LocalDateTime.now());
        sessionMapper.insert(session);

        ChatSessionVO vo = new ChatSessionVO();
        vo.setId(session.getId());
        vo.setTitle(session.getTitle());
        vo.setCreatedAt(session.getCreatedAt());
        vo.setUpdatedAt(session.getUpdatedAt());
        return Result.success(vo);
    }

    @Override
    public Result<?> getSessionList(Long userId) {
        LambdaQueryWrapper<ChatSession> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatSession::getUserId, userId)
               .orderByDesc(ChatSession::getUpdatedAt);
        List<ChatSession> sessions = sessionMapper.selectList(wrapper);
        if (sessions.isEmpty()) {
            return Result.success(List.of());
        }

        List<Long> sessionIds = sessions.stream().map(ChatSession::getId).toList();
        Map<Long, ChatMessage> latestBySession = messageMapper.findLatestBySessionIds(sessionIds).stream()
                .collect(Collectors.toMap(ChatMessage::getSessionId, m -> m, (a, b) -> a));

        List<ChatSessionVO> voList = sessions.stream().map(s -> {
            ChatSessionVO vo = new ChatSessionVO();
            vo.setId(s.getId());
            vo.setTitle(s.getTitle());
            vo.setCreatedAt(s.getCreatedAt());
            vo.setUpdatedAt(s.getUpdatedAt());

            ChatMessage lastMsg = latestBySession.get(s.getId());
            if (lastMsg != null && lastMsg.getContent() != null) {
                String content = lastMsg.getContent();
                vo.setLastMessage(content.length() > 50 ? content.substring(0, 50) + "..." : content);
            }
            return vo;
        }).collect(Collectors.toList());

        return Result.success(voList);
    }

    @Override
    public SseEmitter sendMessageStream(Long userId, ChatMessageRequest request) {
        if (request.getSessionId() == null) {
            throw new ChatValidationException(ResultCode.BAD_REQUEST, "会话ID不能为空");
        }

        ChatSession session = sessionMapper.selectById(request.getSessionId());
        if (session == null || !session.getUserId().equals(userId)) {
            throw new ChatValidationException(ResultCode.NOT_FOUND, "会话不存在");
        }

        String quotaError = aiQuotaService.tryAcquire(userId);
        if (quotaError != null) {
            throw new ChatValidationException(ResultCode.TOO_MANY_REQUESTS, quotaError);
        }

        // 容器默认异步超时只有 30 秒，流式回复必须显式指定超时
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        emitter.onTimeout(() -> {
            cancelled.set(true);
            emitter.complete();
        });
        emitter.onError(e -> cancelled.set(true));
        emitter.onCompletion(() -> cancelled.set(true));

        try {
            chatStreamExecutor.execute(() -> runStream(userId, request, session, emitter, cancelled));
        } catch (TaskRejectedException e) {
            throw new ChatValidationException(ResultCode.SERVICE_UNAVAILABLE, "AI 服务繁忙，请稍后再试");
        }
        return emitter;
    }

    /**
     * 运行在 chat-stream-* 线程上，userId 已在请求线程取出（SecurityContext 不会跨线程传播）
     */
    private void runStream(Long userId, ChatMessageRequest request, ChatSession session,
                           SseEmitter emitter, AtomicBoolean cancelled) {
        StringBuilder reply = new StringBuilder();
        boolean persisted = false;
        boolean degraded = false;
        try {
            // 先提交响应头，客户端不必等到和风数据查询完才拿到连接
            sendSse(emitter, "start", Map.of());

            ChatMessage userMsg = new ChatMessage();
            userMsg.setSessionId(request.getSessionId());
            userMsg.setRole("user");
            userMsg.setContent(request.getContent());
            userMsg.setCreatedAt(LocalDateTime.now());
            messageMapper.insert(userMsg);

            List<DeepSeekService.ChatMessage> history = buildChatHistory(request.getSessionId());
            String city = request.getCity();
            if (city == null || city.isEmpty()) {
                city = userService.getUserCity(userId);
            }
            List<KnowledgeService.Chunk> retrievedChunks = knowledgeService.retrieve(request.getContent());
            List<Map<String, Object>> citations = toCitations(retrievedChunks);
            if (!citations.isEmpty()) {
                sendSse(emitter, "sources", Map.of("citations", citations));
            }
            String systemPrompt = getSystemPrompt(userId, retrievedChunks, city);

            try {
                deepSeekService.chatStreamWithContext(systemPrompt, request.getContent(), history, delta -> {
                    if (cancelled.get()) {
                        throw new StreamCancelledException();
                    }
                    reply.append(delta);
                    sendSse(emitter, "delta", Map.of("content", delta));
                });
                // 上游偶发返回 200 但不带任何 token，按失败降级，避免落库一条空气泡
                if (reply.length() == 0) {
                    throw new IllegalStateException("DeepSeek 流式响应未返回任何内容");
                }
            } catch (StreamCancelledException e) {
                throw e;
            } catch (Exception e) {
                log.error("DeepSeek 流式调用失败，sessionId={}", request.getSessionId(), e);
                if (reply.length() > 0) {
                    persistAssistantReply(request.getSessionId(), reply.toString(), citations);
                    persisted = true;
                    touchSession(session, request.getContent());
                    sendSse(emitter, "error", Map.of("message", "AI 服务中断，已保存部分回复"));
                    return;
                }
                degraded = true;
                reply.append(DEGRADE_REPLY);
                sendSse(emitter, "delta", Map.of("content", DEGRADE_REPLY));
            }

            List<Map<String, Object>> savedCitations = degraded || citations.isEmpty() ? null : citations;
            ChatMessage aiMsg = persistAssistantReply(request.getSessionId(), reply.toString(), savedCitations);
            persisted = true;
            touchSession(session, request.getContent());

            if (!degraded) {
                String replyText = reply.toString();
                String tail = replyText.length() > 1000 ? replyText.substring(replyText.length() - 1000) : replyText;
                userMemoryService.extractAndMergeAsync(userId, request.getContent() + "\n" + tail);
            }

            ChatMessageVO vo = new ChatMessageVO();
            vo.setId(aiMsg.getId());
            vo.setSessionId(aiMsg.getSessionId());
            vo.setRole(aiMsg.getRole());
            vo.setContent(aiMsg.getContent());
            vo.setCitations(aiMsg.getCitations());
            vo.setCreatedAt(aiMsg.getCreatedAt());
            sendSse(emitter, "done", Map.of("message", vo));
        } catch (StreamCancelledException e) {
            log.info("客户端已断开，终止流式输出，sessionId={}", request.getSessionId());
            if (!persisted && reply.length() > 0) {
                persistAssistantReply(request.getSessionId(), reply.toString(), null);
                touchSession(session, request.getContent());
            }
        } catch (Exception e) {
            log.error("流式对话处理失败，sessionId={}", request.getSessionId(), e);
            if (!cancelled.get()) {
                try {
                    sendSse(emitter, "error", Map.of("message", "服务器内部错误"));
                } catch (StreamCancelledException ignored) {
                    // 客户端已断开，无需再通知
                }
            }
        } finally {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // emitter 可能已因超时或断连完成
            }
        }
    }

    private ChatMessage persistAssistantReply(Long sessionId, String content, List<Map<String, Object>> citations) {
        ChatMessage aiMsg = new ChatMessage();
        aiMsg.setSessionId(sessionId);
        aiMsg.setRole("assistant");
        aiMsg.setContent(content);
        if (citations != null && !citations.isEmpty()) {
            aiMsg.setCitations(citations);
        }
        aiMsg.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(aiMsg);
        return aiMsg;
    }

    private List<Map<String, Object>> toCitations(List<KnowledgeService.Chunk> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(chunks.size());
        for (KnowledgeService.Chunk chunk : chunks) {
            Map<String, Object> item = new LinkedHashMap<>();
            if (chunk.knowledgeId() != null) {
                item.put("knowledgeId", chunk.knowledgeId());
            }
            item.put("title", chunk.title() != null && !chunk.title().isBlank() ? chunk.title() : "知识库文档");
            if (chunk.score() != null) {
                item.put("score", Math.round(chunk.score() * 1000.0) / 1000.0);
            }
            String text = chunk.content() != null ? chunk.content().trim().replaceAll("\\s+", " ") : "";
            item.put("snippet", text.length() > 240 ? text.substring(0, 240) + "…" : text);
            out.add(item);
        }
        return out;
    }

    private void touchSession(ChatSession session, String userContent) {
        sessionMapper.touchUpdatedAt(session.getId());

        if (userContent != null && userContent.length() > 0 && "新对话".equals(session.getTitle())) {
            String title = userContent.length() > 20 ? userContent.substring(0, 20) + "..." : userContent;
            session.setTitle(title);
            sessionMapper.updateTitle(session);
        }
    }

    private void sendSse(SseEmitter emitter, String name, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(name).data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new StreamCancelledException(e);
        }
    }

    private String getSystemPrompt(Long userId, List<KnowledgeService.Chunk> chunks, String city) {
        String basePrompt = "你是AQAS空气质量分析系统的智能助手，专业领域包括：\n" +
                "1. 空气质量指标解读（PM2.5、PM10、甲醛、AQI等）\n" +
                "2. 室内外空气质量对比分析\n" +
                "3. 健康风险评估和防护建议\n" +
                "4. 通风、净化等改善方案\n" +
                "5. 国家空气质量标准和规范\n\n";

        basePrompt += userMemoryService.buildMemoryPromptBlock(userId);
        basePrompt += buildKnowledgeBlock(chunks);

        if (city != null && !city.isEmpty()) {
            basePrompt += "用户当前所在位置：" + WeatherCacheService.displayName(city) + "\n";
            
            WeatherDataVO airQuality = fetchAirQualityData(userId, city);
            if (airQuality != null) {
                basePrompt += String.format("\n当前室外空气质量实时数据：\n" +
                        "- AQI指数：%d（%s）\n" +
                        "- PM2.5：%s μg/m³\n" +
                        "- PM10：%s μg/m³\n" +
                        "- 温度：%s°C\n" +
                        "- 湿度：%s%%\n" +
                        "- 风速：%s m/s\n",
                        airQuality.getAqi(),
                        airQuality.getDescription(),
                        airQuality.getPm25(),
                        airQuality.getPm10(),
                        airQuality.getTemperature(),
                        airQuality.getHumidity(),
                        airQuality.getWindSpeed());
                
                basePrompt += "\n请基于以上实时空气质量数据回答用户问题，给出针对性的建议（如是否适合开窗、是否需要净化器等）。\n";
            } else {
                basePrompt += "\n暂无该位置的实时空气质量数据，回答时可以结合该城市的空气质量一般情况进行分析。\n";
            }
            basePrompt += "\n";
        }
        
        basePrompt += "回答要求：\n" +
                "- 简洁专业，有条理\n" +
                "- 使用 Markdown 格式\n" +
                "- 必要时给出具体数值和标准\n" +
                "- 提供可操作的建议\n" +
                "- 如果有实时空气质量数据，优先基于数据给出建议";
        return basePrompt;
    }

    /**
     * 检索不到资料时整段不出现，prompt 与接入知识库之前完全一致。
     */
    private String buildKnowledgeBlock(List<KnowledgeService.Chunk> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return "";
        }
        StringBuilder block = new StringBuilder("【知识库参考资料】\n");
        int index = 1;
        for (KnowledgeService.Chunk chunk : chunks) {
            block.append(index++).append(". ");
            if (chunk.title() != null && !chunk.title().isBlank()) {
                block.append("（出自《").append(chunk.title()).append("》）");
            }
            block.append(chunk.content().trim()).append("\n");
        }
        block.append("\n请优先依据以上资料回答；若与你的常识冲突，以资料为准，并说明出自哪份文档。\n\n");
        return block.toString();
    }
    
    private WeatherDataVO fetchAirQualityData(Long userId, String city) {
        return weatherCacheService.getWeather(userId, city);
    }

    private List<DeepSeekService.ChatMessage> buildChatHistory(Long sessionId) {
        LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessage::getSessionId, sessionId)
               .orderByDesc(ChatMessage::getId)
               .last("LIMIT 10");
        List<ChatMessage> messages = messageMapper.selectList(wrapper);
        if (!messages.isEmpty()) {
            // 最新一条是刚插入的当前提问，不属于历史上下文
            messages.remove(0);
        }
        Collections.reverse(messages);

        List<DeepSeekService.ChatMessage> history = new ArrayList<>();
        for (ChatMessage msg : messages) {
            history.add(new DeepSeekService.ChatMessage(msg.getRole(), msg.getContent()));
        }
        return history;
    }

    @Override
    public Result<?> getMessageHistory(Long userId, Long sessionId) {
        ChatSession session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "会话不存在");
        }

        LambdaQueryWrapper<ChatMessage> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChatMessage::getSessionId, sessionId)
               .orderByAsc(ChatMessage::getCreatedAt);
        List<ChatMessage> messages = messageMapper.selectList(wrapper);

        List<ChatMessageVO> voList = messages.stream().map(m -> {
            ChatMessageVO vo = new ChatMessageVO();
            vo.setId(m.getId());
            vo.setSessionId(m.getSessionId());
            vo.setRole(m.getRole());
            vo.setContent(m.getContent());
            vo.setAnalysisId(m.getAnalysisId());
            vo.setCitations(m.getCitations());
            vo.setCreatedAt(m.getCreatedAt());
            return vo;
        }).collect(Collectors.toList());

        return Result.success(voList);
    }

    @Override
    public Result<?> deleteSession(Long userId, Long sessionId) {
        ChatSession session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "会话不存在");
        }
        messageMapper.delete(new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getSessionId, sessionId));
        sessionMapper.deleteById(sessionId);
        return Result.success("删除成功");
    }
}
