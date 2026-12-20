package com.sslx.aqas.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class ChatMessageVO {
    private Long id;
    private Long sessionId;
    private String role;
    private String content;
    private Long analysisId;
    private List<Map<String, Object>> citations;
    private LocalDateTime createdAt;
}
