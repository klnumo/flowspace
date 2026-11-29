package kz.kaznu.diplom.processplatform.api.dto;

import java.util.List;

public record InstanceDiagramResponse(
        String instanceId,
        String processDefinitionKey,
        int version,
        String status,
        String bpmnXml,
        List<String> activeActivityIds,
        List<String> completedActivityIds,
        List<String> completedFlowIds) {
}
