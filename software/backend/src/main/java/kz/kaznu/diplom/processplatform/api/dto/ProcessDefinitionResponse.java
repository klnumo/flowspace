package kz.kaznu.diplom.processplatform.api.dto;

import java.util.List;

public record ProcessDefinitionResponse(
        String id,
        String key,
        String name,
        int version,
        String tenantId,
        List<FormFieldResponse> startFormFields) {
}
