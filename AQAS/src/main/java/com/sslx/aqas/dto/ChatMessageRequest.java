package com.sslx.aqas.dto;

import lombok.Data;

@Data
public class ChatMessageRequest {
    private Long sessionId;
    private String content;
    private String city;
}
