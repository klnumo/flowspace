package kz.kaznu.diplom.processplatform.audit;

import java.util.List;

public record AuditPageResponse(
        int page,
        int size,
        boolean hasNext,
        List<AuditEntryResponse> items) {
}
