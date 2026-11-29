package kz.kaznu.diplom.processplatform.api.dto;

public record ProcessInstanceResponse(
        String id,
        String processDefinitionKey,
        String businessKey,
        String tenantId,
        String status) {
}
