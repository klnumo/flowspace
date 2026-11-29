package kz.kaznu.diplom.processplatform.api.dto;

import java.time.LocalDate;

/** Показатели за календарный день (UTC). {@code lateTasks} — завершённые в этот день позже срока. */
public record DailyAnalyticsResponse(
        LocalDate date,
        long startedInstances,
        long completedInstances,
        long completedTasks,
        long lateTasks) {
}
