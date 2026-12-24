package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.AskResponse;
import com.nikita.expense_tracker.exception.AiServiceException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests the real HTTP client against a fake Gemini running on localhost: no network, no real key, no cost. */
class GeminiServiceTest {

    private static final String KEY = "SECRET-TEST-KEY-123";

    private HttpServer server;
    private int port;

    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> requestUri = new AtomicReference<>();
    private final AtomicReference<String> keyHeader = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();

    private volatile int status = 200;
    private volatile String responseBody = "";
    private volatile long delayMs = 0;

    @BeforeEach
    void startFakeGemini() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/models", exchange -> {
            calls.incrementAndGet();
            requestUri.set(exchange.getRequestURI().toString());
            keyHeader.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void stopFakeGemini() {
        server.stop(0);
    }

    private GeminiService service(String apiKey, long readTimeoutMs) {
        return new GeminiService(apiKey, "http://localhost:" + port + "/models", "test-model", 1000, readTimeoutMs);
    }

    /** Wraps the JSON the model "wrote" into Gemini's real response envelope. */
    private static String geminiReply(String innerJson) {
        String escaped = innerJson.replace("\\", "\\\\").replace("\"", "\\\"");
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + escaped + "\"}]}}]}";
    }

    private AskResponse ask(GeminiService service) {
        return service.generate("system", "user", AiSchemas.ASK, AskResponse.class);
    }

    @Test
    void generate_parsesTheStructuredReplyIntoTheJavaType() {
        responseBody = geminiReply("{\"summary\":\"Food is your biggest cost\",\"findings\":[\"Food 900.00\"],\"suggestion\":\"Cook more\"}");

        AskResponse answer = ask(service(KEY, 5000));

        assertThat(answer.summary()).isEqualTo("Food is your biggest cost");
        assertThat(answer.findings()).containsExactly("Food 900.00");
        assertThat(answer.suggestion()).isEqualTo("Cook more");
    }

    @Test
    void theApiKeyTravelsInAHeader_neverInTheUrl() {
        responseBody = geminiReply("{\"summary\":\"s\",\"findings\":[],\"suggestion\":\"\"}");

        ask(service(KEY, 5000));

        assertThat(keyHeader.get()).isEqualTo(KEY);
        assertThat(requestUri.get()).doesNotContain(KEY).doesNotContain("key=");
        assertThat(requestBody.get()).doesNotContain(KEY);
    }

    @Test
    void theRequestAsksForSchemaConstrainedJson_fromTheConfiguredModel() {
        responseBody = geminiReply("{\"summary\":\"s\",\"findings\":[],\"suggestion\":\"\"}");

        ask(service(KEY, 5000));

        assertThat(requestUri.get()).isEqualTo("/models/test-model:generateContent");
        assertThat(requestBody.get())
                .contains("\"responseFormat\"")
                .contains("APPLICATION_JSON")
                .contains("\"required\"")
                .contains("systemInstruction");
    }

    @Test
    void anUpstreamError_becomesAGenericMessage_withoutLeakingTheKeyOrTheUpstreamBody() {
        status = 500;
        responseBody = "{\"error\":\"upstream exploded, request was made with " + KEY + "\"}";

        assertThatThrownBy(() -> ask(service(KEY, 5000)))
                .isInstanceOf(AiServiceException.class)
                .hasMessage(GeminiService.UNAVAILABLE)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(KEY).doesNotContain("exploded"));
    }

    @Test
    void aSlowUpstream_timesOutInsteadOfHangingTheApp() {
        responseBody = geminiReply("{\"summary\":\"s\",\"findings\":[],\"suggestion\":\"\"}");
        delayMs = 2500;

        long started = System.currentTimeMillis();
        assertThatThrownBy(() -> ask(service(KEY, 300)))
                .isInstanceOf(AiServiceException.class)
                .hasMessage(GeminiService.UNAVAILABLE);
        assertThat(System.currentTimeMillis() - started).isLessThan(2000);
    }

    @Test
    void aReplyThatIsNotValidJson_isRejectedAsUnreadable() {
        responseBody = geminiReply("Sure! Here is your answer in plain English.");

        assertThatThrownBy(() -> ask(service(KEY, 5000)))
                .isInstanceOf(AiServiceException.class)
                .hasMessage(GeminiService.UNREADABLE);
    }

    @Test
    void aReplyWithNoCandidates_isRejectedAsUnreadable() {
        responseBody = "{\"candidates\":[]}";

        assertThatThrownBy(() -> ask(service(KEY, 5000)))
                .isInstanceOf(AiServiceException.class)
                .hasMessage(GeminiService.UNREADABLE);
    }

    @Test
    void withoutAKey_itReportsNotConfigured_andNeverCallsOut() {
        assertThatThrownBy(() -> ask(service("", 5000)))
                .isInstanceOf(AiServiceException.class)
                .hasMessage(GeminiService.NOT_CONFIGURED);
        assertThat(calls.get()).isZero();
    }
}
