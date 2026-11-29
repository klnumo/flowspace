package kz.kaznu.diplom.processplatform.api.dto;

import jakarta.validation.constraints.Size;

import java.util.HashMap;
import java.util.Map;

public record StartProcessRequest(
        @Size(max = 255) String businessKey,
        @Size(max = 100) Map<String, Object> variables) {

    public Map<String, Object> variablesOrEmpty() {
        return variables == null ? Map.of() : new HashMap<>(variables);
    }
}
