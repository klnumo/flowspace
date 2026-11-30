package kz.kaznu.diplom.processplatform.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * {@code truncated}: the period holds more history rows than the server reads for one report
 * (process-platform.analytics.max-rows); details cover only the newest rows.
 */
public record ProcessAnalyticsResponse(
        Instant generatedAt,
        Instant from,
        Instant to,
        List<TaskAnalyticsResponse> tasks,
        InstanceSummaryResponse instances,
        OverdueSummaryResponse overdue,
        List<DailyAnalyticsResponse> daily,
        boolean truncated) {
}
