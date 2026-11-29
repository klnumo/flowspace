package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The correction loop and the provider chain against a scripted local OpenAI-compatible server. */
class ProcessDraftServiceTest {

    private static final String INVALID = "{\"schemaVersion\":\"1.0\"}";

    private final ArrayDeque<Reply> primaryReplies = new ArrayDeque<>();
    private final ArrayDeque<Reply> fallbackReplies = new ArrayDeque<>();
    private final List<Request> requests = new ArrayList<>();
    private HttpServer server;
    private String validDraft;

    @BeforeEach
    void startServer() throws IOException {
        try (InputStream input = new ClassPathResource("ai/examples/leave-request.json").getInputStream()) {
            validDraft = AiTestSupport.OBJECT_MAPPER.readTree(input).path("dsl").toString();
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serve("primary", primaryReplies);
        serve("fallback", fallbackReplies);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void returnsAnInvalidDraftToTheModelWithTheValidationErrors() throws IOException {
        primaryReplies.add(answer(INVALID));
        primaryReplies.add(answer("```json\n" + validDraft + "\n```"));
        List<DraftAttempt> attempts = new ArrayList<>();

        ProcessDraftResponse response = service(Map.of()).generate("Отпуск", attempts::add);

        assertThat(response.bpmnXml()).contains("leaveRequest");
        assertThat(response.warnings()).anyMatch(warning -> warning.contains("попытка 2"));
        assertThat(attempts).extracting(DraftAttempt::valid).containsExactly(false, true);
        JsonNode first = requests.get(0).body().path("messages");
        JsonNode second = requests.get(1).body().path("messages");
        assertThat(second.size()).isEqualTo(first.size() + 2);
        assertThat(second.get(first.size()).path("role").asText()).isEqualTo("assistant");
        assertThat(second.get(first.size()).path("content").asText()).isEqualTo(INVALID);
        assertThat(second.get(first.size() + 1).path("content").asText())
                .contains("failed validation", "does not match the process schema", "elements");
    }

    @Test
    void stopsAfterThreeCorrections() {
        for (int i = 0; i < 5; i++) primaryReplies.add(answer(INVALID));

        assertThatThrownBy(() -> service(Map.of()).generate("Отпуск"))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("after 4 attempt(s)");
        assertThat(requests).hasSize(4);
        // Only the latest rejected draft is resent, so the dialogue does not grow with every correction.
        assertThat(requests.get(3).body().path("messages").size())
                .isEqualTo(requests.get(1).body().path("messages").size());
    }

    @Test
    void correctsAnAnswerThatGroqRejectedAsInvalidJson() {
        primaryReplies.add(new Reply(400,
                "{\"error\":{\"code\":\"json_validate_failed\",\"failed_generation\":\"{broken\"}}", null));
        primaryReplies.add(answer(validDraft));

        service(Map.of()).generate("Отпуск");

        assertThat(requests).hasSize(2);
        assertThat(requests.get(1).body().toString()).contains("{broken", "invalid JSON");
    }

    @Test
    void usesTheFallbackProviderWhenThePrimaryOneFails() {
        primaryReplies.add(new Reply(429, "{\"error\":\"quota\"}", null));
        fallbackReplies.add(answer(validDraft));

        ProcessDraftResponse response = service(Map.of()).generate("Отпуск");

        assertThat(response.warnings()).anyMatch(warning -> warning.contains("запасным AI-провайдером «gemini»"));
        assertThat(requests).extracting(Request::provider).containsExactly("primary", "fallback");
        assertThat(requests.get(0).authorization()).isEqualTo("Bearer primary-key");
        assertThat(requests.get(1).authorization()).isEqualTo("Bearer fallback-key");
        assertThat(requests.get(1).body().path("model").asText()).isEqualTo("fallback-model");
    }

    @Test
    void waitsForTheRateLimitWhenNoOtherProviderIsConfigured() {
        primaryReplies.add(new Reply(429, "{\"error\":\"slow down\"}", "0"));
        primaryReplies.add(answer(validDraft));
        List<DraftAttempt> attempts = new ArrayList<>();

        service(Map.of("AI_FALLBACK_PROVIDERS", "none")).generate("Отпуск", attempts::add);

        assertThat(requests).hasSize(2);
        assertThat(attempts).singleElement()
                .satisfies(attempt -> assertThat(attempt.waitedTotal()).isPositive());
    }

    @Test
    void reportsEveryProviderWhenAllFailAndHidesTheKeys() {
        primaryReplies.add(new Reply(401, "{\"error\":\"bad key primary-key\"}", null));
        fallbackReplies.add(new Reply(500, "{\"error\":\"boom\"}", null));

        assertThatThrownBy(() -> service(Map.of()).generate("Отпуск"))
                .isInstanceOf(AIProviderException.class)
                .hasMessageContaining("custom: HTTP 401")
                .hasMessageContaining("gemini: HTTP 500")
                .hasMessageNotContaining("primary-key");
    }

    @Test
    void autoFallbacksNeedAKeyAndAreOffForPrivateEndpoints() {
        assertThat(providers(Map.of())).containsExactly("groq");
        assertThat(providers(Map.of("GROQ_API_KEY", "a", "GEMINI_API_KEY", "b", "OPENROUTER_API_KEY", "c")))
                .containsExactly("groq", "gemini", "openrouter");
        assertThat(providers(Map.of("AI_PROVIDER", "gemini", "GROQ_API_KEY", "a")))
                .containsExactly("gemini", "groq");
        assertThat(providers(Map.of("AI_PROVIDER", "ollama", "GEMINI_API_KEY", "b")))
                .containsExactly("ollama");
        assertThat(providers(Map.of("AI_BASE_URL", "http://10.0.2.2:11434/v1", "GEMINI_API_KEY", "b")))
                .containsExactly("custom");
        assertThat(providers(Map.of("AI_FALLBACK_PROVIDERS", "ollama,unknown")))
                .containsExactly("groq", "ollama");
    }

    @Test
    void neverSendsAPresetKeyToAnOverriddenAddress() {
        primaryReplies.add(answer(validDraft));

        service(Map.of("AI_API_KEY", "", "AI_FALLBACK_PROVIDERS", "none")).generate("Отпуск");

        assertThat(requests.get(0).authorization()).isNull();
    }

    private List<String> providers(Map<String, Object> variables) {
        AiProperties properties = AiTestSupport.properties(variables);
        return new LlmClient(org.springframework.web.client.RestClient.builder(),
                AiTestSupport.OBJECT_MAPPER, properties).providerNames();
    }

    private ProcessDraftService service(Map<String, Object> overrides) {
        Map<String, Object> variables = new HashMap<>();
        // The primary preset is redirected to the scripted server, with its own explicit key.
        variables.put("AI_BASE_URL", url("primary"));
        variables.put("AI_API_KEY", "primary-key");
        variables.put("GROQ_API_KEY", "preset-key-must-stay-private");
        variables.put("AI_FALLBACK_PROVIDERS", "gemini");
        variables.put("GEMINI_API_KEY", "fallback-key");
        variables.put("GEMINI_MODEL", "fallback-model");
        variables.put("process-platform.ai.providers.gemini.base-url", url("fallback"));
        variables.putAll(overrides);
        return AiTestSupport.service(AiTestSupport.properties(variables));
    }

    private String url(String provider) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + provider;
    }

    private void serve(String provider, ArrayDeque<Reply> replies) {
        server.createContext("/" + provider + "/chat/completions", exchange -> {
            JsonNode body = AiTestSupport.OBJECT_MAPPER.readTree(exchange.getRequestBody().readAllBytes());
            requests.add(new Request(provider, exchange.getRequestHeaders().getFirst("Authorization"), body));
            Reply reply = replies.isEmpty() ? new Reply(500, "unexpected request", null) : replies.removeFirst();
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (reply.retryAfter() != null) exchange.getResponseHeaders().add("Retry-After", reply.retryAfter());
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    private static Reply answer(String content) {
        var response = AiTestSupport.OBJECT_MAPPER.createObjectNode();
        response.putArray("choices").addObject().putObject("message").put("content", content);
        return new Reply(200, response.toString(), null);
    }

    private record Reply(int status, String body, String retryAfter) {
    }

    private record Request(String provider, String authorization, JsonNode body) {
    }
}
