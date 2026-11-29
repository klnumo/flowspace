package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProcessDslValidatorTest {

    private ProcessDslValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ProcessDslValidator(new ObjectMapper());
    }

    @Test
    void acceptsSchemaConformantConnectedProcess() {
        assertThat(validator.validate(validDsl()).path("process").path("key").asText())
                .isEqualTo("approvalFlow");
    }

    @Test
    void rejectsUnknownRoleReferences() {
        String invalid = validDsl().replace("\"roleRef\":\"manager\"", "\"roleRef\":\"missing\"");
        assertThatThrownBy(() -> validator.validate(invalid))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("unknown role");
    }

    @Test
    void rejectsDisconnectedProcessElements() {
        String invalid = validDsl().replace(
                "\"elements\": [",
                "\"elements\": [{\"id\":\"orphan\",\"type\":\"endEvent\",\"name\":\"Недостижимый конец\"},");
        assertThatThrownBy(() -> validator.validate(invalid))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("reachable");
    }

    @Test
    void rejectsMalformedSchema() {
        assertThatThrownBy(() -> validator.validate("{\"schemaVersion\":\"1.0\"}"))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void rejectsExecutableExpressionLanguageInGatewayCondition() {
        String invalid = validDsl().replace(
                "${approved == true}",
                "${T(java.lang.Runtime).getRuntime().exec('bad')}");
        assertThatThrownBy(() -> validator.validate(invalid))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("safe comparison expression subset");
    }

    private static String validDsl() {
        return """
                {
                  "schemaVersion": "1.0",
                  "process": {"key":"approvalFlow","name":"Согласование","version":1},
                  "roles": [{"id":"manager","name":"Согласующий"}],
                  "fields": [],
                  "elements": [
                    {"id":"start","type":"startEvent","name":"Начало"},
                    {"id":"review","type":"userTask","name":"Проверить","roleRef":"manager"},
                    {"id":"decision","type":"exclusiveGateway","name":"Решение","defaultFlowRef":"flowNo"},
                    {"id":"approved","type":"endEvent","name":"Одобрено"},
                    {"id":"rejected","type":"endEvent","name":"Отклонено"}
                  ],
                  "flows": [
                    {"id":"flowStart","sourceRef":"start","targetRef":"review"},
                    {"id":"flowReview","sourceRef":"review","targetRef":"decision"},
                    {"id":"flowYes","sourceRef":"decision","targetRef":"approved","conditionExpression":"${approved == true}"},
                    {"id":"flowNo","sourceRef":"decision","targetRef":"rejected"}
                  ]
                }
                """;
    }
}
