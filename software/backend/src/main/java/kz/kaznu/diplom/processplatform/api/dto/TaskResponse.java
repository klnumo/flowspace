package kz.kaznu.diplom.processplatform.api.dto;

import java.time.Instant;
import java.util.List;

public record TaskResponse(
        String id,
        String name,
        String processInstanceId,
        String assignee,
        Instant createdAt,
        Instant dueDate,
        boolean overdue,
        boolean claimable,
        List<String> candidateGroups,
        List<String> candidateUsers,
        List<FormFieldResponse> formFields) {
}
