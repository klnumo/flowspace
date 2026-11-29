package kz.kaznu.diplom.processplatform.api.dto;

/**
 * Сводка по экземплярам процессов. Запущенные и завершённые считаются за период,
 * активные — на текущий момент. Средняя длительность — по завершённым за период.
 */
public record InstanceSummaryResponse(
        long startedCount,
        long completedCount,
        long activeCount,
        double averageDurationSeconds) {
}
