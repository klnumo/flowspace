package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.Map;

/** Builds the AI pipeline from application.yml without the Spring context and the database. */
final class AiTestSupport {

    static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private AiTestSupport() {
    }

    /** Real configuration: application.yml with the process environment on top. */
    static AiProperties properties(StandardEnvironment environment) {
        try {
            new YamlPropertySourceLoader()
                    .load("application", new ClassPathResource("application.yml"))
                    .forEach(environment.getPropertySources()::addLast);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        return Binder.get(environment).bind("process-platform.ai", AiProperties.class).get();
    }

    /** Hermetic variant for unit tests: only the given variables, nothing from the machine. */
    static AiProperties properties(Map<String, Object> variables) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("test", variables));
        return properties(environment);
    }

    static ProcessDraftService service(AiProperties properties) {
        ProcessDslValidator validator = new ProcessDslValidator(OBJECT_MAPPER);
        return new ProcessDraftService(
                new LlmClient(RestClient.builder(), OBJECT_MAPPER, properties),
                new DraftPrompts(OBJECT_MAPPER),
                validator,
                new ProcessDslToBpmnTransformer(),
                new BpmnToDslConverter(OBJECT_MAPPER, validator),
                properties);
    }
}
