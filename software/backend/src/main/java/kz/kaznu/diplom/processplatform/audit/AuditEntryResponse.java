package kz.kaznu.diplom.processplatform.audit;

import java.time.Instant;

public record AuditEntryResponse(
        long id,
        Instant occurredAt,
        String actor,
        String actorName,
        String action,
        String targetType,
        String targetId,
        String details) {
}
