package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.exception.AiServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Thin client for the Gemini API that asks for STRUCTURED JSON output.
 * - API key travels in the x-goog-api-key HEADER, never in the URL (URLs end up in logs and error messages).
 * - Hard connect/read timeouts, so a stalled AI call cannot hang the app.
 * - The reply must match a JSON schema (sent to Gemini) and must parse into the expected Java type;
 *   otherwise the caller gets a clean AiServiceException. Raw upstream text/errors are never returned to users.
 */
@Service
public class GeminiService {

    private static final Logger log = LoggerFactory.getLogger(GeminiService.class);

    static final String UNAVAILABLE = "The AI assistant is temporarily unavailable. Please try again later.";
    static final String UNREADABLE = "The AI assistant returned an unreadable answer. Please try again.";
    static final String NOT_CONFIGURED = "The AI assistant is not configured right now.";

    private final RestClient restClient;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final String apiKey;
    private final String endpoint;

    public GeminiService(
            @Value("${gemini.api.key:}") String apiKey,
            @Value("${gemini.api.base-url}") String baseUrl,
            @Value("${gemini.model}") String model,
            @Value("${gemini.timeout.connect-ms:3000}") long connectTimeoutMs,
            @Value("${gemini.timeout.read-ms:30000}") long readTimeoutMs) {
        this.apiKey = apiKey;
        String trimmedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = trimmedBase + "/" + model + ":generateContent";

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** Asks Gemini for JSON matching {@code schema} and maps it onto {@code type}. */
    public <T> T generate(String systemPrompt, String userText, Map<String, Object> schema, Class<T> type) {
        String json = callForJson(systemPrompt, userText, schema);
        try {
            T result = jsonMapper.readValue(json, type);
            if (result == null) {
                throw new IllegalStateException("null result");
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("Could not map the Gemini reply onto {}", type.getSimpleName());
            throw new AiServiceException(UNREADABLE);
        }
    }

    private String callForJson(String systemPrompt, String userText, Map<String, Object> schema) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new AiServiceException(NOT_CONFIGURED);
        }

        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userText)))),
                "generationConfig", Map.of(
                        "temperature", 0.2,
                        "responseFormat", Map.of("text", Map.of(
                                "mimeType", "APPLICATION_JSON",
                                "schema", schema))));

        try {
            Map<String, Object> response = restClient.post()
                    .uri(endpoint)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return extractText(response);
        } catch (RestClientResponseException e) {
            log.warn("Gemini call failed with HTTP status {}", e.getStatusCode().value());
            throw new AiServiceException(UNAVAILABLE);
        } catch (RestClientException e) {
            log.warn("Gemini call failed: {}", e.getClass().getSimpleName());
            throw new AiServiceException(UNAVAILABLE);
        }
    }

    @SuppressWarnings("unchecked")
    private String extractText(Map<String, Object> response) {
        try {
            List<Map<String, Object>> candidates = (List<Map<String, Object>>) response.get("candidates");
            Map<String, Object> content = (Map<String, Object>) candidates.get(0).get("content");
            List<Map<String, Object>> parts = (List<Map<String, Object>>) content.get("parts");
            StringBuilder text = new StringBuilder();
            for (Map<String, Object> part : parts) {
                if (Boolean.TRUE.equals(part.get("thought"))) {
                    continue;   // skip the model's reasoning summaries, keep only the answer
                }
                if (part.get("text") instanceof String s) {
                    text.append(s);
                }
            }
            String result = text.toString().trim();
            if (result.isEmpty()) {
                throw new IllegalStateException("empty text");
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("Could not read the Gemini response structure");
            throw new AiServiceException(UNREADABLE);
        }
    }
}
