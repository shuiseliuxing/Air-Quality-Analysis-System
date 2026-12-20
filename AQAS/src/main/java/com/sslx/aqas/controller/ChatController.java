package com.sslx.aqas.controller;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.dto.ChatMessageRequest;
import com.sslx.aqas.dto.ChatSessionRequest;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @PostMapping("/session")
    public Result<?> createSession(@RequestBody(required = false) ChatSessionRequest request) {
        if (request == null) request = new ChatSessionRequest();
        return chatService.createSession(SecurityUtils.getCurrentUserId(), request);
    }

    @GetMapping("/sessions")
    public Result<?> getSessionList() {
        return chatService.getSessionList(SecurityUtils.getCurrentUserId());
    }

    @PostMapping("/message/stream")
    public SseEmitter sendMessageStream(@RequestBody ChatMessageRequest request) {
        return chatService.sendMessageStream(SecurityUtils.getCurrentUserId(), request);
    }

    @GetMapping("/messages/{sessionId}")
    public Result<?> getMessageHistory(@PathVariable Long sessionId) {
        return chatService.getMessageHistory(SecurityUtils.getCurrentUserId(), sessionId);
    }

    @DeleteMapping("/session/{sessionId}")
    public Result<?> deleteSession(@PathVariable Long sessionId) {
        return chatService.deleteSession(SecurityUtils.getCurrentUserId(), sessionId);
    }
}
