package kz.kaznu.diplom.processplatform.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Settings of the OpenAI-compatible LLM providers, see {@code process-platform.ai} in application.yml.
 *
 * @param provider          preset name of the primary provider
 * @param fallbackProviders presets tried when the primary one fails; the single value {@code auto} picks them
 * @param baseUrl           overrides the primary preset when not blank (AI_BASE_URL)
 * @param model             overrides the primary preset when not blank (AI_MODEL)
 * @param apiKey            overrides the primary preset when not blank (AI_API_KEY)
 * @param maxCorrections    how many times an invalid draft is sent back to the model (0..5)
 * @param readTimeout       timeout of one provider call
 * @param timeBudget        no new provider call is started after this much time was spent on one request
 * @param maxRateLimitWait  longest pause accepted after HTTP 429/503 when no other provider can answer
 */
@ConfigurationProperties("process-platform.ai")
public record AiProperties(
        @DefaultValue("groq") String provider,
        @DefaultValue("auto") List<String> fallbackProviders,
        String baseUrl,
        String model,
        String apiKey,
        @DefaultValue("3") int maxCorrections,
        @DefaultValue("90s") Duration readTimeout,
        @DefaultValue("240s") Duration timeBudget,
        @DefaultValue("30s") Duration maxRateLimitWait,
        @DefaultValue Map<String, Provider> providers) {

    /**
     * @param reasoningEffort optional {@code reasoning_effort} request parameter, only for models that accept it
     * @param requiresApiKey  a fallback preset without a key is skipped unless this is false
     */
    public record Provider(
            String baseUrl,
            String model,
            String apiKey,
            String reasoningEffort,
            @DefaultValue("true") boolean requiresApiKey) {
    }
}
