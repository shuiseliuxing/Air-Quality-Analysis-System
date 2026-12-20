package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.ChatMessageRequest;
import com.sslx.aqas.dto.ChatSessionRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

public interface ChatService {

    Result<?> createSession(Long userId, ChatSessionRequest request);

    Result<?> getSessionList(Long userId);

    SseEmitter sendMessageStream(Long userId, ChatMessageRequest request);

    Result<?> getMessageHistory(Long userId, Long sessionId);

    Result<?> deleteSession(Long userId, Long sessionId);
}
