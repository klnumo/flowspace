package kz.kaznu.diplom.processplatform.api.dto;

import java.time.Instant;
import java.util.List;

public record ProcessAnalyticsResponse(
        Instant generatedAt,
        Instant from,
        Instant to,
        List<TaskAnalyticsResponse> tasks,
        InstanceSummaryResponse instances,
        OverdueSummaryResponse overdue,
        List<DailyAnalyticsResponse> daily) {
}
