package kz.kaznu.diplom.processplatform.api.dto;

import java.time.Instant;
import java.util.List;

public record TaskResponse(
        String id,
        String name,
        String processInstanceId,
        String assignee,
        /** Who delegated the task; it can be returned to this user. */
        String owner,
        String ownerName,
        boolean escalated,
        Instant createdAt,
        Instant dueDate,
        boolean overdue,
        boolean claimable,
        List<String> candidateGroups,
        List<String> candidateUsers,
        List<FormFieldResponse> formFields) {
}
