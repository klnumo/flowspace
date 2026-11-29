package kz.kaznu.diplom.processplatform.api.dto;

/**
 * Метрики одного шага (userTask). {@code overdueCount} — завершённые за период позже срока
 * плюс открытые задачи с прошедшим сроком.
 */
public record TaskAnalyticsResponse(
        String processDefinitionKey,
        String taskDefinitionKey,
        String taskName,
        long completedCount,
        double averageDurationSeconds,
        double medianDurationSeconds,
        double maxDurationSeconds,
        long overdueCount) {
}
