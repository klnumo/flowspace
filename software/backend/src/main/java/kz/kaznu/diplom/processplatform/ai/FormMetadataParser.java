package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException;
import kz.kaznu.diplom.processplatform.api.dto.FormFieldResponse;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.StreamSupport;

@Component
public class FormMetadataParser {

    public static final String DOCUMENTATION_MARKER = "FLOWSPACE_FORM_SCHEMA_V1:";

    private final ObjectMapper objectMapper;

    public FormMetadataParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<FormFieldResponse> parse(String documentation) {
        if (documentation == null) return List.of();
        int markerIndex = documentation.indexOf(DOCUMENTATION_MARKER);
        if (markerIndex < 0) return List.of();

        String json = documentation.substring(markerIndex + DOCUMENTATION_MARKER.length()).trim();
        try {
            JsonNode fields = objectMapper.readTree(json);
            if (fields == null || !fields.isArray()) {
                throw new InvalidProcessDefinitionException("BPMN form metadata must be a JSON array.");
            }
            return StreamSupport.stream(fields.spliterator(), false)
                    .map(this::toResponse)
                    .toList();
        } catch (JsonProcessingException exception) {
            throw new InvalidProcessDefinitionException("BPMN form metadata is invalid.");
        }
    }

    private FormFieldResponse toResponse(JsonNode field) {
        if (!field.isObject()
                || !field.path("id").isTextual()
                || !field.path("label").isTextual()
                || !field.path("type").isTextual()) {
            throw new InvalidProcessDefinitionException("BPMN form metadata contains an invalid field.");
        }
        List<Object> options = field.path("enum").isArray()
                ? objectMapper.convertValue(field.path("enum"), new TypeReference<List<Object>>() {})
                : List.of();
        return new FormFieldResponse(
                field.path("id").asText(),
                field.path("label").asText(),
                field.path("type").asText(),
                field.path("required").asBoolean(false),
                integerOrNull(field.path("minLength")),
                integerOrNull(field.path("maxLength")),
                numberOrNull(field.path("minimum")),
                numberOrNull(field.path("maximum")),
                options);
    }

    private static Integer integerOrNull(JsonNode value) {
        return value.isNumber() ? value.intValue() : null;
    }

    private static Double numberOrNull(JsonNode value) {
        return value.isNumber() ? value.doubleValue() : null;
    }
}
