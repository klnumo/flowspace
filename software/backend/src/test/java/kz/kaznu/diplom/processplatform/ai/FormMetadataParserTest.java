package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FormMetadataParserTest {

    private final FormMetadataParser parser = new FormMetadataParser(new ObjectMapper());

    @Test
    void parsesValidatedFormFieldsFromBpmnDocumentation() {
        var fields = parser.parse("""
                Approval request
                FLOWSPACE_FORM_SCHEMA_V1:[{"id":"amount","label":"Amount","type":"number","required":true,"minimum":1,"enum":[1,2]}]
                """);

        assertThat(fields).hasSize(1);
        assertThat(fields.get(0).id()).isEqualTo("amount");
        assertThat(fields.get(0).required()).isTrue();
        assertThat(fields.get(0).minimum()).isEqualTo(1.0);
        assertThat(fields.get(0).options()).extracting(Object::toString).contains("1", "2");
    }

    @Test
    void rejectsMalformedMarkedMetadataInsteadOfSilentlyDroppingFields() {
        assertThatThrownBy(() -> parser.parse("FLOWSPACE_FORM_SCHEMA_V1:not-json"))
                .hasMessageContaining("BPMN form metadata is invalid");
    }

    @Test
    void returnsNoFieldsForLegacyBpmnWithoutFormMetadata() {
        assertThat(parser.parse("No form metadata")).isEmpty();
    }
}
