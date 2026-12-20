package com.sslx.aqas.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sslx.aqas.common.StreamCancelledException;
import com.sslx.aqas.config.DeepSeekConfig;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeepSeekService {

    private final DeepSeekConfig config;
    private final StatsLogService statsLogService;
    // 同步调用要等完整生成（含推理思考），max-tokens 16K 时首字节可达数分钟；
    // 无超时会永久占死调用线程（报告/记忆提取池），读超时放宽到 240s
    private final RestTemplate restTemplate = newRestTemplate();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static RestTemplate newRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(240));
        return new RestTemplate(factory);
    }

    @Data
    public static class ChatMessage {
        private String role;
        private String content;

        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    @Data
    public static class ChatRequest {
        private String model;
        private List<ChatMessage> messages;
        @JsonProperty("max_tokens")
        private Integer maxTokens;
        private Double temperature;
        private boolean stream;
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("stream_options")
        private StreamOptions streamOptions;

        public ChatRequest(List<ChatMessage> messages, boolean stream) {
            this.model = "deepseek-chat";
            this.messages = messages;
            this.maxTokens = 2048;
            this.temperature = 0.7;
            this.stream = stream;
        }
    }

    @Data
    public static class StreamOptions {
        @JsonProperty("include_usage")
        private boolean includeUsage;

        public StreamOptions(boolean includeUsage) {
            this.includeUsage = includeUsage;
        }
    }

    @Data
    public static class ChatResponse {
        private String id;
        private String object;
        private Long created;
        private String model;
        private List<Choice> choices;
        private Usage usage;

        @Data
        public static class Choice {
            private Integer index;
            private ChatMessage message;
            @JsonProperty("finish_reason")
            private String finishReason;
        }

        @Data
        public static class Usage {
            @JsonProperty("prompt_tokens")
            private Integer promptTokens;
            @JsonProperty("completion_tokens")
            private Integer completionTokens;
            @JsonProperty("total_tokens")
            private Integer totalTokens;
        }

        public String getContent() {
            if (choices != null && !choices.isEmpty()) {
                Choice choice = choices.get(0);
                if (choice.getMessage() != null) {
                    return choice.getMessage().getContent();
                }
            }
            return "";
        }

        public int getTotalTokens() {
            return usage != null ? usage.getTotalTokens() : 0;
        }
    }

    public ChatResponse chat(List<ChatMessage> messages) {
        String url = config.getBaseUrl() + "/chat/completions";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(config.getApiKey());

        ChatRequest request = new ChatRequest(messages, false);
        request.setModel(config.getModel());
        request.setMaxTokens(config.getMaxTokens());
        request.setTemperature(config.getTemperature());

        HttpEntity<ChatRequest> entity = new HttpEntity<>(request, headers);

        try {
            ResponseEntity<ChatResponse> response = restTemplate.postForEntity(
                    url, entity, ChatResponse.class);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                ChatResponse body = response.getBody();
                ChatResponse.Usage u = body.getUsage();
                statsLogService.logAiCall(config.getModel(),
                        u != null ? u.getPromptTokens() : null,
                        u != null ? u.getCompletionTokens() : null,
                        u != null ? u.getTotalTokens() : null, "chat");
                return body;
            } else {
                log.error("DeepSeek API 调用失败: {}", response.getStatusCode());
                throw new RuntimeException("AI 服务调用失败");
            }
        } catch (Exception e) {
            log.error("DeepSeek API 调用异常: {}", e.getMessage(), e);
            throw new RuntimeException("AI 服务调用异常: " + e.getMessage(), e);
        }
    }

    /**
     * 阻塞式流式调用，每收到一段增量文本就回调 onDelta。
     * onDelta 抛出 StreamCancelledException 会终止读取并断开上游连接。
     */
    public void chatStream(List<ChatMessage> messages, Consumer<String> onDelta) {
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(config.getBaseUrl() + "/chat/completions"))
                .timeout(Duration.ofMinutes(4))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + config.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(buildStreamRequestBody(messages), StandardCharsets.UTF_8))
                .build();

        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("AI 服务调用被中断", e);
        } catch (IOException e) {
            log.error("DeepSeek 流式调用异常: {}", e.getMessage(), e);
            throw new RuntimeException("AI 服务调用异常: " + e.getMessage(), e);
        }

        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) {
                String errorBody = new String(in.readNBytes(512), StandardCharsets.UTF_8);
                log.error("DeepSeek 流式调用失败: HTTP {}, 响应: {}", response.statusCode(), errorBody);
                throw new RuntimeException("DeepSeek 流式调用失败: HTTP " + response.statusCode());
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            int deltaCount = 0;
            String nonDataSample = null;
            String finishReason = null;
            Integer promptTokens = null, completionTokens = null, totalTokens = null;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.startsWith(":") || !line.startsWith("data:")) {
                    if (nonDataSample == null && !line.isEmpty()) {
                        nonDataSample = line;
                    }
                    continue;
                }

                String payload = line.substring(5);
                if (payload.startsWith(" ")) {
                    payload = payload.substring(1);
                }
                if ("[DONE]".equals(payload)) {
                    break;
                }

                String content;
                try {
                    JsonNode root = objectMapper.readTree(payload);
                    JsonNode usage = root.path("usage");
                    if (usage.isObject()) {
                        promptTokens = usage.path("prompt_tokens").asInt(0);
                        completionTokens = usage.path("completion_tokens").asInt(0);
                        totalTokens = usage.path("total_tokens").asInt(0);
                    }
                    JsonNode choice = root.path("choices").path(0);
                    String fr = choice.path("finish_reason").asText(null);
                    if (fr != null && !fr.isEmpty()) {
                        finishReason = fr;
                    }
                    JsonNode node = choice.path("delta").path("content");
                    content = node.isMissingNode() || node.isNull() ? null : node.asText();
                } catch (JsonProcessingException e) {
                    log.debug("跳过无法解析的流式数据块: {}", payload);
                    continue;
                }

                if (content != null && !content.isEmpty()) {
                    deltaCount++;
                    onDelta.accept(content);
                }
            }
            if (deltaCount == 0) {
                // finish_reason=length 通常意味着推理模型把 max-tokens 全耗在思考阶段
                log.warn("DeepSeek 流式响应 200 但未包含任何内容片段，finish_reason={}，首个非 data 行: {}",
                        finishReason, nonDataSample);
            }
            statsLogService.logAiCall(config.getModel(), promptTokens, completionTokens, totalTokens, "stream");
        } catch (StreamCancelledException e) {
            throw e;
        } catch (IOException e) {
            log.error("读取 DeepSeek 流式响应失败: {}", e.getMessage(), e);
            throw new RuntimeException("AI 服务流式读取异常: " + e.getMessage(), e);
        }
    }

    private String buildStreamRequestBody(List<ChatMessage> messages) {
        ChatRequest request = new ChatRequest(messages, true);
        request.setModel(config.getModel());
        request.setMaxTokens(config.getMaxTokens());
        request.setTemperature(config.getTemperature());
        request.setStreamOptions(new StreamOptions(true));

        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("构造 AI 请求失败", e);
        }
    }

    public void chatStreamWithContext(String systemPrompt, String userMessage,
                                      List<ChatMessage> history, Consumer<String> onDelta) {
        chatStream(buildMessages(systemPrompt, userMessage, history), onDelta);
    }

    private List<ChatMessage> buildMessages(String systemPrompt, String userMessage, List<ChatMessage> history) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(new ChatMessage("system", systemPrompt));

        if (history != null) {
            messages.addAll(history);
        }

        messages.add(new ChatMessage("user", userMessage));
        return messages;
    }
}
