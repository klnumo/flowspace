package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chat completions over a chain of OpenAI-compatible providers: the primary one first, then the fallbacks.
 * A provider failure (HTTP error, timeout, empty answer) moves on to the next provider. The content of an
 * answer is not judged here; an invalid draft is corrected by {@link ProcessDraftService}.
 */
@Component
@EnableConfigurationProperties(AiProperties.class)
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    private static final List<String> AUTO_FALLBACKS = List.of("groq", "gemini", "openrouter");
    private static final int MAX_WAITS_PER_COMPLETION = 3;
    private static final Duration OVERLOAD_PAUSE = Duration.ofSeconds(5);
    private static final Pattern CODE_FENCE = Pattern.compile("^```(?:json)?\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final Pattern THINKING = Pattern.compile("^<think>.*?</think>\\s*", Pattern.DOTALL);
    private static final Pattern RETRY_DELAY = Pattern.compile(
            "(?:\"retryDelay\"\\s*:\\s*\"|try again in )(?:(\\d+)m)?(\\d+(?:\\.\\d+)?)s");

    private final ObjectMapper objectMapper;
    private final List<Endpoint> chain;
    private final Duration timeBudget;
    private final Duration maxRateLimitWait;

    public LlmClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper, AiProperties properties) {
        this.objectMapper = objectMapper;
        this.timeBudget = properties.timeBudget();
        this.maxRateLimitWait = properties.maxRateLimitWait();
        this.chain = buildChain(restClientBuilder, properties);
        log.info("AI provider chain: {}", chain.stream()
                .map(endpoint -> endpoint.name() + " (" + endpoint.model() + ")")
                .toList());
    }

    /** Starts the time budget of one drafting request. */
    Session newSession() {
        return new Session(System.nanoTime() + timeBudget.toNanos());
    }

    /** Names of the configured providers in the order they are tried. */
    List<String> providerNames() {
        return chain.stream().map(Endpoint::name).toList();
    }

    String primaryModel() {
        return chain.get(0).model();
    }

    Completion complete(Session session, List<Map<String, String>> messages) {
        int waits = 0;
        while (true) {
            List<String> failures = new ArrayList<>();
            ProviderFailure lastFailure = null;
            Duration shortestPause = null;
            int pausedProvider = 0;
            // The provider that answered last in this session goes first.
            int first = session.preferred;
            for (int offset = 0; offset < chain.size(); offset++) {
                if (offset > 0 && session.expired()) break;
                int index = (first + offset) % chain.size();
                Endpoint endpoint = chain.get(index);
                try {
                    Completion completion = call(endpoint, messages);
                    session.preferred = index;
                    return completion;
                } catch (ProviderFailure failure) {
                    log.warn("AI provider {} failed: {}", endpoint.name(), failure.getMessage());
                    failures.add(endpoint.name() + ": " + failure.getMessage());
                    lastFailure = failure;
                    if (failure.retryAfter != null
                            && (shortestPause == null || failure.retryAfter.compareTo(shortestPause) < 0)) {
                        shortestPause = failure.retryAfter;
                        pausedProvider = index;
                    }
                }
            }
            if (shortestPause != null
                    && waits < MAX_WAITS_PER_COMPLETION
                    && shortestPause.compareTo(maxRateLimitWait) <= 0
                    && System.nanoTime() + shortestPause.toNanos() < session.deadlineNanos) {
                pause(shortestPause);
                session.waited = session.waited.plus(shortestPause);
                session.preferred = pausedProvider;
                waits++;
                continue;
            }
            String detail = chain.size() == 1
                    ? "The AI provider failed. " + failures.get(0)
                    : "All configured AI providers failed. " + String.join(" | ", failures);
            throw new AIProviderException(detail, lastFailure);
        }
    }

    private Completion call(Endpoint endpoint, List<Map<String, String>> messages) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", endpoint.model());
        body.put("temperature", 0.1);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", messages);
        if (!endpoint.reasoningEffort().isBlank()) body.put("reasoning_effort", endpoint.reasoningEffort());

        JsonNode response;
        try {
            response = endpoint.client().post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException exception) {
            String rejected = rejectedGeneration(exception);
            if (rejected != null) {
                // Groq refuses an answer that is not JSON with HTTP 400. That is a bad draft, not a dead provider.
                return new Completion(endpoint.name(), endpoint.model(), rejected, false);
            }
            throw httpFailure(endpoint, exception);
        } catch (RestClientException exception) {
            throw new ProviderFailure(
                    "the provider could not be reached or did not answer in time. "
                            + "Check the base URL, network access, and that the provider is running.",
                    null, exception);
        }

        JsonNode content = response == null ? null : response.at("/choices/0/message/content");
        if (content == null || !content.isTextual() || content.asText().isBlank()) {
            throw new ProviderFailure("the provider returned an empty process draft.", null, null);
        }
        return new Completion(
                endpoint.name(),
                response.path("model").asText(endpoint.model()),
                clean(content.asText()),
                "length".equals(response.at("/choices/0/finish_reason").asText()));
    }

    private String rejectedGeneration(RestClientResponseException exception) {
        if (exception.getStatusCode().value() != 400) return null;
        try {
            JsonNode error = objectMapper.readTree(exception.getResponseBodyAsString()).path("error");
            return "json_validate_failed".equals(error.path("code").asText())
                    ? error.path("failed_generation").asText()
                    : null;
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }

    private static ProviderFailure httpFailure(Endpoint endpoint, RestClientResponseException exception) {
        int status = exception.getStatusCode().value();
        String responseBody = exception.getResponseBodyAsString();
        String providerMessage = responseBody;
        if (!endpoint.apiKey().isBlank()) providerMessage = providerMessage.replace(endpoint.apiKey(), "[redacted]");
        providerMessage = providerMessage
                .replaceAll("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [redacted]")
                .replaceAll("(?i)(api[-_ ]?key|authorization)\\s*[:=]\\s*[^,}\\s]+", "$1=[redacted]")
                .replaceAll("\\s+", " ")
                .trim();
        if (providerMessage.length() > 300) providerMessage = providerMessage.substring(0, 300);
        String detail = providerMessage.isBlank()
                ? "HTTP %d.".formatted(status)
                : "HTTP %d: %s".formatted(status, providerMessage);
        Duration retryAfter = status == 429 || status == 503
                ? retryAfter(status, exception.getResponseHeaders(), responseBody)
                : null;
        return new ProviderFailure(detail, retryAfter, exception);
    }

    /** Null when the provider gives no hint: an exhausted daily quota must not be waited for. */
    private static Duration retryAfter(int status, HttpHeaders headers, String body) {
        String header = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (header != null && header.matches("\\d{1,6}(\\.\\d+)?")) {
            return seconds(Double.parseDouble(header));
        }
        Matcher matcher = RETRY_DELAY.matcher(body);
        if (matcher.find()) {
            double minutes = matcher.group(1) == null ? 0 : Double.parseDouble(matcher.group(1));
            return seconds(minutes * 60 + Double.parseDouble(matcher.group(2)));
        }
        return status == 503 ? OVERLOAD_PAUSE : null;
    }

    private static Duration seconds(double value) {
        // One extra second so the retry does not arrive just before the limit resets.
        return Duration.ofMillis(Math.round(value * 1000) + 1000);
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AIProviderException("Interrupted while waiting for the AI provider rate limit.", exception);
        }
    }

    private static String clean(String content) {
        String text = THINKING.matcher(content.trim()).replaceFirst("");
        Matcher matcher = CODE_FENCE.matcher(text);
        return matcher.matches() ? matcher.group(1).trim() : text;
    }

    private static List<Endpoint> buildChain(RestClient.Builder builder, AiProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(properties.readTimeout());

        String primaryName = properties.provider().trim();
        AiProperties.Provider preset = properties.providers().get(primaryName);
        String presetUrl = preset == null ? "" : text(preset.baseUrl());
        String baseUrl = firstNonBlank(properties.baseUrl(), presetUrl);
        String model = firstNonBlank(properties.model(), preset == null ? "" : text(preset.model()));
        if (baseUrl.isBlank() || model.isBlank()) {
            throw new IllegalStateException("Unknown AI provider '" + primaryName + "'. Use one of "
                    + properties.providers().keySet() + " or set AI_BASE_URL and AI_MODEL.");
        }
        boolean customUrl = !withoutSlash(baseUrl).equals(withoutSlash(presetUrl));
        // A preset key belongs to the preset endpoint and is never sent to a different address.
        String apiKey = firstNonBlank(
                properties.apiKey(), preset == null || customUrl ? "" : text(preset.apiKey()));
        // The preset reasoning effort is only known to be accepted by the preset model.
        String effort = preset == null || customUrl || !model.equals(text(preset.model()))
                ? "" : text(preset.reasoningEffort());

        List<Endpoint> endpoints = new ArrayList<>();
        // An overridden address is not the preset provider, so errors and warnings must not name it so.
        String primaryLabel = customUrl ? "custom" : primaryName;
        endpoints.add(endpoint(builder, requestFactory, primaryLabel, baseUrl, model, apiKey, effort));

        // A local or custom primary endpoint may be chosen to keep descriptions private, so "auto" adds
        // no cloud fallback to it; they have to be listed explicitly.
        boolean privatePrimary = customUrl || (preset != null && !preset.requiresApiKey());
        Set<String> names = new LinkedHashSet<>();
        for (String entry : properties.fallbackProviders()) {
            String name = entry.trim();
            if (name.equals("auto")) {
                if (!privatePrimary) names.addAll(AUTO_FALLBACKS);
            } else if (!name.isEmpty() && !name.equals("none")) {
                names.add(name);
            }
        }
        names.remove(primaryLabel);
        for (String name : names) {
            AiProperties.Provider fallback = properties.providers().get(name);
            if (fallback == null) {
                log.warn("Unknown AI fallback provider '{}' is ignored.", name);
                continue;
            }
            if (fallback.requiresApiKey() && text(fallback.apiKey()).isBlank()) continue;
            endpoints.add(endpoint(builder, requestFactory, name, text(fallback.baseUrl()),
                    text(fallback.model()), text(fallback.apiKey()), text(fallback.reasoningEffort())));
        }
        return List.copyOf(endpoints);
    }

    private static Endpoint endpoint(
            RestClient.Builder builder,
            SimpleClientHttpRequestFactory requestFactory,
            String name, String baseUrl, String model, String apiKey, String reasoningEffort) {
        RestClient.Builder own = builder.clone().requestFactory(requestFactory).baseUrl(baseUrl);
        if (!apiKey.isBlank()) own.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        return new Endpoint(name, model, apiKey, reasoningEffort, own.build());
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static String firstNonBlank(String first, String second) {
        return text(first).isBlank() ? second : text(first);
    }

    private static String withoutSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    record Completion(String provider, String model, String content, boolean truncated) {
    }

    static final class Session {
        private final long deadlineNanos;
        private int preferred;
        private Duration waited = Duration.ZERO;

        private Session(long deadlineNanos) {
            this.deadlineNanos = deadlineNanos;
        }

        boolean expired() {
            return System.nanoTime() >= deadlineNanos;
        }

        /** Total time spent waiting for rate limits. */
        Duration waited() {
            return waited;
        }
    }

    private record Endpoint(String name, String model, String apiKey, String reasoningEffort, RestClient client) {
        @Override
        public String toString() {
            return name + " (" + model + ")";
        }
    }

    private static final class ProviderFailure extends RuntimeException {
        private final transient Duration retryAfter;

        private ProviderFailure(String message, Duration retryAfter, Throwable cause) {
            super(message, cause);
            this.retryAfter = retryAfter;
        }
    }
}
