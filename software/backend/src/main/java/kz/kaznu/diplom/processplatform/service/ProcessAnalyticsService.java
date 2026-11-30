package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.dto.DailyAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.InstanceSummaryResponse;
import kz.kaznu.diplom.processplatform.api.dto.OverdueSummaryResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.TaskAnalyticsResponse;
import org.flowable.common.engine.api.query.Query;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.flowable.task.api.history.HistoricTaskInstanceQuery;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ProcessAnalyticsService {

    private final HistoryService historyService;
    private final RepositoryService repositoryService;
    private final int maxRows;
    private final int batchSize;

    public ProcessAnalyticsService(
            HistoryService historyService,
            RepositoryService repositoryService,
            @Value("${process-platform.analytics.max-rows:20000}") int maxRows,
            @Value("${process-platform.analytics.batch-size:500}") int batchSize) {
        if (maxRows < 1 || batchSize < 1) {
            throw new IllegalArgumentException("process-platform.analytics limits must be positive");
        }
        this.historyService = historyService;
        this.repositoryService = repositoryService;
        this.maxRows = maxRows;
        this.batchSize = batchSize;
    }

    /**
     * History is read in batches, newest first, and reduced on the fly to durations and counters, so entities are
     * not accumulated in memory. Each query reads at most {@code max-rows} rows; if there are more, the report is
     * marked {@code truncated}: instance and task totals stay exact, while durations, late completions, per-step
     * figures and daily dynamics describe only the rows read.
     */
    @Transactional(readOnly = true)
    public ProcessAnalyticsResponse summarize(String tenantId, int days, Instant now) {
        Instant from = now.minus(days, ChronoUnit.DAYS);
        Date fromDate = Date.from(from);
        Date nowDate = Date.from(now);
        boolean truncated = false;

        StepAccumulator steps = new StepAccumulator();
        truncated |= forEachRow(historyService
                .createHistoricActivityInstanceQuery()
                .activityTenantId(tenantId)
                .activityType("userTask")
                .finished()
                .finishedAfter(fromDate)
                .finishedBefore(nowDate)
                .orderByHistoricActivityInstanceEndTime().desc()
                .orderByHistoricActivityInstanceId().asc(), steps::addActivity);

        // Завершённые за период задачи; удалённые (отменённые) не учитываются.
        Map<LocalDate, Long> tasksByDay = new HashMap<>();
        Map<LocalDate, Long> lateByDay = new HashMap<>();
        long[] completedLate = new long[1];
        truncated |= forEachRow(completedTasks(tenantId, fromDate, nowDate)
                .orderByHistoricTaskInstanceEndTime().desc()
                .orderByTaskId().asc(), task -> {
            if (task.getEndTime() == null || !task.getEndTime().before(nowDate)) {
                return;
            }
            countDay(tasksByDay, task.getEndTime());
            if (isCompletedLate(task)) {
                completedLate[0]++;
                countDay(lateByDay, task.getEndTime());
                steps.addOverdue(task);
            }
        });
        long completedTaskCount = completedTasks(tenantId, fromDate, nowDate).count();
        long completedWithoutDueDate = completedTasks(tenantId, fromDate, nowDate).withoutTaskDueDate().count();

        // Открытые задачи — срез на текущий момент, независимо от выбранного периода.
        truncated |= forEachRow(historyService
                .createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .taskDueBefore(nowDate)
                .orderByTaskDueDate().asc()
                .orderByTaskId().asc(), steps::addOverdue);
        long openOverdue = historyService.createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .taskDueBefore(nowDate)
                .count();
        long openCount = historyService.createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .count();
        long openWithoutDueDate = historyService.createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .withoutTaskDueDate()
                .count();

        Map<LocalDate, Long> startedByDay = new HashMap<>();
        HistoricProcessInstanceQuery started = historyService
                .createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .startedAfter(fromDate)
                .startedBefore(nowDate);
        long startedCount = started.count();
        truncated |= forEachRow(started
                .orderByProcessInstanceStartTime().desc()
                .orderByProcessInstanceId().asc(), instance -> countDay(startedByDay, instance.getStartTime()));

        Map<LocalDate, Long> finishedByDay = new HashMap<>();
        // Sum and number of durations of completed instances, for the average.
        long[] instanceDurations = new long[2];
        HistoricProcessInstanceQuery completed = historyService
                .createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .finished()
                .notDeleted()
                .finishedAfter(fromDate)
                .finishedBefore(nowDate);
        long completedCount = completed.count();
        truncated |= forEachRow(completed
                .orderByProcessInstanceEndTime().desc()
                .orderByProcessInstanceId().asc(), instance -> {
            countDay(finishedByDay, instance.getEndTime());
            if (instance.getStartTime() != null && instance.getEndTime() != null) {
                long duration = durationMillis(instance.getStartTime(), instance.getEndTime());
                if (duration >= 0) {
                    instanceDurations[0] += duration;
                    instanceDurations[1]++;
                }
            }
        });
        long activeInstances = historyService.createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .unfinished()
                .count();
        double averageInstanceMillis = instanceDurations[1] == 0
                ? 0
                : (double) instanceDurations[0] / instanceDurations[1];

        return new ProcessAnalyticsResponse(
                now,
                from,
                now,
                taskMetrics(tenantId, steps),
                new InstanceSummaryResponse(
                        startedCount, completedCount, activeInstances, toSeconds(averageInstanceMillis)),
                overdueSummary(completedTaskCount, completedTaskCount - completedWithoutDueDate,
                        completedLate[0], openOverdue, openCount, openCount - openWithoutDueDate),
                dailyMetrics(from, now, startedByDay, finishedByDay, tasksByDay, lateByDay),
                truncated);
    }

    private HistoricTaskInstanceQuery completedTasks(String tenantId, Date from, Date to) {
        // Flowable 7.0.1: top-level taskCompletedAfter/Before are joined with an unparenthesized SQL OR, which
        // drops the tenant filter. Each bound therefore gets its own or()/endOr() block, which is parenthesized.
        return historyService
                .createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .finished()
                .taskWithoutDeleteReason()
                .or().taskCompletedAfter(from).endOr()
                .or().taskCompletedBefore(to).endOr();
    }

    /** Passes at most {@code maxRows} rows to {@code consumer}; returns true if more rows exist. */
    private <T> boolean forEachRow(Query<?, T> query, Consumer<T> consumer) {
        int offset = 0;
        while (offset < maxRows) {
            int limit = Math.min(batchSize, maxRows - offset);
            List<T> rows = query.listPage(offset, limit);
            rows.forEach(consumer);
            if (rows.size() < limit) {
                return false;
            }
            offset += limit;
        }
        return !query.listPage(offset, 1).isEmpty();
    }

    private List<TaskAnalyticsResponse> taskMetrics(String tenantId, StepAccumulator steps) {
        Set<String> definitionIds = Stream.concat(
                        steps.durations.keySet().stream(), steps.overdue.keySet().stream())
                .map(StepSource::processDefinitionId)
                .collect(Collectors.toSet());
        Map<String, String> definitionKeys = definitionKeys(tenantId, definitionIds);

        // Версии одного процесса объединяются по ключу определения.
        Map<TaskKey, List<Long>> durations = new LinkedHashMap<>();
        Map<TaskKey, String> names = new LinkedHashMap<>();
        steps.durations.forEach((source, values) -> {
            TaskKey key = taskKey(definitionKeys, source.processDefinitionId(), source.taskDefinitionKey());
            durations.computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(values);
            names.putIfAbsent(key, steps.activityNames.get(source));
        });

        // Шаг только с открытыми просроченными задачами тоже попадает в отчёт (completedCount = 0).
        Map<TaskKey, Long> overdueCounts = new LinkedHashMap<>();
        steps.overdue.forEach((source, count) -> {
            TaskKey key = taskKey(definitionKeys, source.processDefinitionId(), source.taskDefinitionKey());
            overdueCounts.merge(key, count, Long::sum);
            durations.computeIfAbsent(key, ignored -> new ArrayList<>());
            names.putIfAbsent(key, steps.overdueNames.get(source));
        });

        return durations.entrySet().stream()
                .map(entry -> toResponse(
                        entry.getKey(),
                        names.get(entry.getKey()),
                        entry.getValue(),
                        overdueCounts.getOrDefault(entry.getKey(), 0L)))
                .sorted(Comparator.comparingDouble(TaskAnalyticsResponse::averageDurationSeconds).reversed()
                        .thenComparing(Comparator.comparingLong(TaskAnalyticsResponse::overdueCount).reversed()))
                .toList();
    }

    /** Ключи всех нужных определений одним запросом (без N+1), только в пределах tenant. */
    private Map<String, String> definitionKeys(String tenantId, Set<String> definitionIds) {
        if (definitionIds.isEmpty()) {
            return Map.of();
        }
        return repositoryService.createProcessDefinitionQuery()
                .processDefinitionIds(definitionIds)
                .processDefinitionTenantId(tenantId)
                .list()
                .stream()
                .collect(Collectors.toMap(ProcessDefinition::getId, ProcessDefinition::getKey));
    }

    private static TaskKey taskKey(Map<String, String> definitionKeys, String definitionId, String taskKey) {
        // Если определение удалено, а история осталась, показываем его идентификатор.
        return new TaskKey(definitionKeys.getOrDefault(definitionId, definitionId), taskKey);
    }

    private static OverdueSummaryResponse overdueSummary(
            long completedCount,
            long completedWithDueDate,
            long completedLate,
            long openOverdue,
            long openCount,
            long openWithDueDate) {
        long withDueDate = openWithDueDate + completedWithDueDate;
        long overdue = completedLate + openOverdue;
        double share = withDueDate == 0 ? 0 : (double) overdue / withDueDate;
        return new OverdueSummaryResponse(
                completedCount, openCount, withDueDate, completedLate, openOverdue, overdue,
                Math.round(share * 10_000) / 10_000.0);
    }

    /** Все календарные дни (UTC) от начала периода до {@code now}, включая дни без событий. */
    private static List<DailyAnalyticsResponse> dailyMetrics(
            Instant from,
            Instant now,
            Map<LocalDate, Long> started,
            Map<LocalDate, Long> finished,
            Map<LocalDate, Long> tasks,
            Map<LocalDate, Long> late) {
        return toUtcDate(from).datesUntil(toUtcDate(now).plusDays(1))
                .map(date -> new DailyAnalyticsResponse(
                        date,
                        started.getOrDefault(date, 0L),
                        finished.getOrDefault(date, 0L),
                        tasks.getOrDefault(date, 0L),
                        late.getOrDefault(date, 0L)))
                .toList();
    }

    private static void countDay(Map<LocalDate, Long> counts, Date time) {
        if (time != null) {
            counts.merge(toUtcDate(time.toInstant()), 1L, Long::sum);
        }
    }

    private static LocalDate toUtcDate(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }

    private static boolean isCompletedLate(HistoricTaskInstance task) {
        return task.getDueDate() != null
                && task.getEndTime() != null
                && task.getEndTime().after(task.getDueDate());
    }

    private static long durationMillis(Date start, Date end) {
        return Duration.between(start.toInstant(), end.toInstant()).toMillis();
    }

    private static TaskAnalyticsResponse toResponse(
            TaskKey key, String taskName, List<Long> values, long overdueCount) {
        List<Long> sorted = values.stream().sorted().toList();
        double average = values.stream().mapToLong(Long::longValue).average().orElse(0);
        double median = 0;
        double max = 0;
        if (!sorted.isEmpty()) {
            median = sorted.size() % 2 == 1
                    ? sorted.get(sorted.size() / 2)
                    : (sorted.get(sorted.size() / 2 - 1) + sorted.get(sorted.size() / 2)) / 2.0;
            max = sorted.get(sorted.size() - 1);
        }
        return new TaskAnalyticsResponse(
                key.processDefinitionKey(),
                key.taskDefinitionKey(),
                taskName == null ? key.taskDefinitionKey() : taskName,
                values.size(),
                toSeconds(average),
                toSeconds(median),
                toSeconds(max),
                overdueCount);
    }

    private static double toSeconds(double millis) {
        return Math.round(millis / 10.0) / 100.0;
    }

    private record TaskKey(String processDefinitionKey, String taskDefinitionKey) {
    }

    private record StepSource(String processDefinitionId, String taskDefinitionKey) {
    }

    /** Compact per-step data collected while history rows are streamed. */
    private static final class StepAccumulator {

        private final Map<StepSource, List<Long>> durations = new LinkedHashMap<>();
        private final Map<StepSource, String> activityNames = new HashMap<>();
        private final Map<StepSource, Long> overdue = new LinkedHashMap<>();
        private final Map<StepSource, String> overdueNames = new HashMap<>();

        private void addActivity(HistoricActivityInstance activity) {
            if (activity.getStartTime() == null || activity.getEndTime() == null) {
                return;
            }
            long duration = durationMillis(activity.getStartTime(), activity.getEndTime());
            if (duration < 0) {
                return;
            }
            StepSource source = new StepSource(activity.getProcessDefinitionId(), activity.getActivityId());
            durations.computeIfAbsent(source, ignored -> new ArrayList<>()).add(duration);
            activityNames.putIfAbsent(source, activity.getActivityName());
        }

        private void addOverdue(HistoricTaskInstance task) {
            if (task.getProcessDefinitionId() == null || task.getProcessDefinitionId().isBlank()) {
                return;
            }
            StepSource source = new StepSource(task.getProcessDefinitionId(), task.getTaskDefinitionKey());
            overdue.merge(source, 1L, Long::sum);
            overdueNames.putIfAbsent(source, task.getName());
        }
    }
}
