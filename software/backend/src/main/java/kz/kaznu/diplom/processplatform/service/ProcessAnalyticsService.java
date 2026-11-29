package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.dto.DailyAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.InstanceSummaryResponse;
import kz.kaznu.diplom.processplatform.api.dto.OverdueSummaryResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.TaskAnalyticsResponse;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.task.api.history.HistoricTaskInstance;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ProcessAnalyticsService {

    private final HistoryService historyService;
    private final RepositoryService repositoryService;

    public ProcessAnalyticsService(HistoryService historyService, RepositoryService repositoryService) {
        this.historyService = historyService;
        this.repositoryService = repositoryService;
    }

    @Transactional(readOnly = true)
    public ProcessAnalyticsResponse summarize(String tenantId, int days, Instant now) {
        Instant from = now.minus(days, ChronoUnit.DAYS);
        Date fromDate = Date.from(from);
        Date nowDate = Date.from(now);

        List<HistoricActivityInstance> activities = historyService
                .createHistoricActivityInstanceQuery()
                .activityTenantId(tenantId)
                .activityType("userTask")
                .finished()
                .finishedAfter(fromDate)
                .finishedBefore(nowDate)
                .list();

        // Завершённые за период задачи; удалённые (отменённые) не учитываются.
        List<HistoricTaskInstance> completedTasks = historyService
                .createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .finished()
                .taskWithoutDeleteReason()
                // Flowable 7.0.1: top-level taskCompletedAfter/Before are joined with an unparenthesized SQL OR,
                // which drops the tenant filter. Inside or()/endOr() the condition is parenthesized; the upper
                // bound is applied below.
                .or().taskCompletedAfter(fromDate).endOr()
                .list()
                .stream()
                .filter(task -> task.getEndTime() != null && task.getEndTime().before(nowDate))
                .toList();
        List<HistoricTaskInstance> completedLate = completedTasks.stream()
                .filter(ProcessAnalyticsService::isCompletedLate)
                .toList();

        // Открытые задачи — срез на текущий момент, независимо от выбранного периода.
        List<HistoricTaskInstance> openOverdue = historyService
                .createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .taskDueBefore(nowDate)
                .list();
        long openCount = historyService.createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .count();
        long openWithoutDueDate = historyService.createHistoricTaskInstanceQuery()
                .taskTenantId(tenantId)
                .unfinished()
                .withoutTaskDueDate()
                .count();

        List<HistoricProcessInstance> startedInstances = historyService
                .createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .startedAfter(fromDate)
                .startedBefore(nowDate)
                .list();
        List<HistoricProcessInstance> completedInstances = historyService
                .createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .finished()
                .notDeleted()
                .finishedAfter(fromDate)
                .finishedBefore(nowDate)
                .list();
        long activeInstances = historyService.createHistoricProcessInstanceQuery()
                .processInstanceTenantId(tenantId)
                .unfinished()
                .count();

        return new ProcessAnalyticsResponse(
                now,
                from,
                now,
                taskMetrics(tenantId, activities, completedLate, openOverdue),
                instanceSummary(startedInstances, completedInstances, activeInstances),
                overdueSummary(completedTasks, completedLate.size(), openOverdue.size(),
                        openCount, openCount - openWithoutDueDate),
                dailyMetrics(from, now, startedInstances, completedInstances, completedTasks));
    }

    private List<TaskAnalyticsResponse> taskMetrics(
            String tenantId,
            List<HistoricActivityInstance> activities,
            List<HistoricTaskInstance> completedLate,
            List<HistoricTaskInstance> openOverdue) {
        List<HistoricTaskInstance> overdueTasks = Stream.concat(completedLate.stream(), openOverdue.stream())
                .filter(task -> task.getProcessDefinitionId() != null && !task.getProcessDefinitionId().isBlank())
                .toList();
        Map<String, String> definitionKeys = definitionKeys(tenantId, Stream.concat(
                        activities.stream().map(HistoricActivityInstance::getProcessDefinitionId),
                        overdueTasks.stream().map(HistoricTaskInstance::getProcessDefinitionId))
                .collect(Collectors.toSet()));

        Map<TaskKey, List<Long>> durations = new LinkedHashMap<>();
        Map<TaskKey, String> names = new LinkedHashMap<>();
        for (HistoricActivityInstance activity : activities) {
            if (activity.getStartTime() == null || activity.getEndTime() == null) {
                continue;
            }
            long duration = durationMillis(activity.getStartTime(), activity.getEndTime());
            if (duration < 0) {
                continue;
            }
            TaskKey key = taskKey(definitionKeys, activity.getProcessDefinitionId(), activity.getActivityId());
            durations.computeIfAbsent(key, ignored -> new ArrayList<>()).add(duration);
            names.putIfAbsent(key, activity.getActivityName());
        }

        // Шаг только с открытыми просроченными задачами тоже попадает в отчёт (completedCount = 0).
        Map<TaskKey, Long> overdueCounts = new LinkedHashMap<>();
        for (HistoricTaskInstance task : overdueTasks) {
            TaskKey key = taskKey(definitionKeys, task.getProcessDefinitionId(), task.getTaskDefinitionKey());
            overdueCounts.merge(key, 1L, Long::sum);
            durations.computeIfAbsent(key, ignored -> new ArrayList<>());
            names.putIfAbsent(key, task.getName());
        }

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

    private static InstanceSummaryResponse instanceSummary(
            List<HistoricProcessInstance> started,
            List<HistoricProcessInstance> completed,
            long activeCount) {
        double averageMillis = completed.stream()
                .filter(instance -> instance.getStartTime() != null && instance.getEndTime() != null)
                .mapToLong(instance -> durationMillis(instance.getStartTime(), instance.getEndTime()))
                .filter(duration -> duration >= 0)
                .average()
                .orElse(0);
        return new InstanceSummaryResponse(
                started.size(), completed.size(), activeCount, toSeconds(averageMillis));
    }

    private static OverdueSummaryResponse overdueSummary(
            List<HistoricTaskInstance> completed,
            long completedLate,
            long openOverdue,
            long openCount,
            long openWithDueDate) {
        long withDueDate = openWithDueDate
                + completed.stream().filter(task -> task.getDueDate() != null).count();
        long overdue = completedLate + openOverdue;
        double share = withDueDate == 0 ? 0 : (double) overdue / withDueDate;
        return new OverdueSummaryResponse(
                completed.size(), openCount, withDueDate, completedLate, openOverdue, overdue,
                Math.round(share * 10_000) / 10_000.0);
    }

    /** Все календарные дни (UTC) от начала периода до {@code now}, включая дни без событий. */
    private static List<DailyAnalyticsResponse> dailyMetrics(
            Instant from,
            Instant now,
            List<HistoricProcessInstance> startedInstances,
            List<HistoricProcessInstance> completedInstances,
            List<HistoricTaskInstance> completedTasks) {
        Map<LocalDate, Long> started = countByDay(startedInstances, HistoricProcessInstance::getStartTime);
        Map<LocalDate, Long> finished = countByDay(completedInstances, HistoricProcessInstance::getEndTime);
        Map<LocalDate, Long> tasks = countByDay(completedTasks, HistoricTaskInstance::getEndTime);
        Map<LocalDate, Long> late = countByDay(
                completedTasks.stream().filter(ProcessAnalyticsService::isCompletedLate).toList(),
                HistoricTaskInstance::getEndTime);

        return toUtcDate(from).datesUntil(toUtcDate(now).plusDays(1))
                .map(date -> new DailyAnalyticsResponse(
                        date,
                        started.getOrDefault(date, 0L),
                        finished.getOrDefault(date, 0L),
                        tasks.getOrDefault(date, 0L),
                        late.getOrDefault(date, 0L)))
                .toList();
    }

    private static <T> Map<LocalDate, Long> countByDay(List<T> items, Function<T, Date> time) {
        return items.stream()
                .map(time)
                .filter(value -> value != null)
                .collect(Collectors.groupingBy(value -> toUtcDate(value.toInstant()), Collectors.counting()));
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
}
