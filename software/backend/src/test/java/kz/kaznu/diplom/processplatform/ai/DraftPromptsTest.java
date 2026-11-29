package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DraftPromptsTest {

    @Test
    void everyFewShotExampleIsAValidDeployableDraft() throws IOException {
        ProcessDslValidator validator = new ProcessDslValidator(AiTestSupport.OBJECT_MAPPER);
        ProcessDslToBpmnTransformer transformer = new ProcessDslToBpmnTransformer();
        try (DraftChecks checks = new DraftChecks()) {
            for (String resource : DraftPrompts.EXAMPLE_RESOURCES) {
                try (InputStream input = new ClassPathResource(resource).getInputStream()) {
                    JsonNode example = AiTestSupport.OBJECT_MAPPER.readTree(input);
                    JsonNode dsl = validator.validate(example.path("dsl").toString());

                    assertThat(checks.deploymentError(transformer.transform(dsl))).as(resource).isNull();
                    assertThat(DraftChecks.conditionProblems(dsl)).as(resource).isEmpty();
                }
            }
        }
    }

    @Test
    void generationShowsExamplesBeforeTheDescription() {
        List<Map<String, String>> messages = new DraftPrompts(AiTestSupport.OBJECT_MAPPER).generation("Описание");

        assertThat(messages).extracting(message -> message.get("role"))
                .containsExactly("system", "user", "assistant", "user", "assistant", "user");
        assertThat(messages.get(0).get("content")).contains("JSON Schema", "urn:kaznu:process-dsl:1.0");
        assertThat(messages.get(messages.size() - 1).get("content")).isEqualTo("Описание");
    }

    @Test
    void conditionCheckRejectsVariablesThatNoEarlierTaskFills() throws IOException {
        JsonNode dsl = AiTestSupport.OBJECT_MAPPER.readTree("""
                {"fields":[{"id":"approved","type":"boolean"}],
                 "elements":[{"id":"gate","type":"exclusiveGateway"}],
                 "flows":[{"id":"yes","sourceRef":"gate","targetRef":"end","conditionExpression":"${approved == true}"},
                          {"id":"other","sourceRef":"gate","targetRef":"end","conditionExpression":"${unknown == 1}"}]}
                """);

        assertThat(DraftChecks.conditionProblems(dsl)).containsExactly(
                "Field approved is not filled by a task before the gateway.",
                "Variable unknown is not a declared field.");
    }
}
