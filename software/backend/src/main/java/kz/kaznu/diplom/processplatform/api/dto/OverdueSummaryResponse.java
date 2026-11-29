package kz.kaznu.diplom.processplatform.api.dto;

/**
 * Просроченные задачи: завершённые за период позже dueDate плюс открытые с прошедшим dueDate.
 * {@code overdueShare} — доля (0..1) среди задач со сроком; 0, если таких задач нет.
 */
public record OverdueSummaryResponse(
        long completedTaskCount,
        long openTaskCount,
        long tasksWithDueDateCount,
        long completedLateCount,
        long openOverdueCount,
        long overdueCount,
        double overdueShare) {
}
