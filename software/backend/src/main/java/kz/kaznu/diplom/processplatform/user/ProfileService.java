package kz.kaznu.diplom.processplatform.user;

import kz.kaznu.diplom.processplatform.notification.EmailNotifier;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.TaskQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ProfileService {

    private final TaskService taskService;
    private final HistoryService historyService;
    private final RepositoryService repositoryService;
    private final PreferenceService preferences;
    private final EmailNotifier email;

    public ProfileService(
            TaskService taskService,
            HistoryService historyService,
            RepositoryService repositoryService,
            PreferenceService preferences,
            EmailNotifier email) {
        this.taskService = taskService;
        this.historyService = historyService;
        this.repositoryService = repositoryService;
        this.preferences = preferences;
        this.email = email;
    }

    @Transactional(readOnly = true)
    public ProfileResponse profile(CurrentUser user) {
        TaskQuery available = taskService.createTaskQuery().taskTenantId(user.tenantId()).taskUnassigned();
        available = user.groups().isEmpty()
                ? available.taskCandidateUser(user.userId())
                : available.or().taskCandidateUser(user.userId()).taskCandidateGroupIn(user.groups()).endOr();
        ProfileResponse.Stats stats = new ProfileResponse.Stats(
                assigned(user).count(),
                assigned(user).taskDueBefore(new Date()).count(),
                available.count(),
                historyService.createHistoricTaskInstanceQuery()
                        .taskTenantId(user.tenantId()).taskAssignee(user.userId()).finished().count(),
                historyService.createHistoricProcessInstanceQuery()
                        .processInstanceTenantId(user.tenantId()).startedBy(user.userId()).unfinished().count(),
                historyService.createHistoricProcessInstanceQuery()
                        .processInstanceTenantId(user.tenantId()).startedBy(user.userId()).finished().count());
        return new ProfileResponse(
                user.userId(), user.username(), user.displayName(), user.email(), user.tenantId(), user.groups(),
                user.canWrite(), user.tenantAdmin(), stats, preferences.get(user.tenantId(), user.userId()),
                email.isEnabled(), Arrays.stream(NotificationType.values()).map(Enum::name).toList());
    }

    /** The newest process instances started by the user. */
    @Transactional(readOnly = true)
    public List<OwnProcessResponse> ownProcesses(CurrentUser user, int limit) {
        Map<String, String> names = new HashMap<>();
        return historyService.createHistoricProcessInstanceQuery()
                .processInstanceTenantId(user.tenantId())
                .startedBy(user.userId())
                .orderByProcessInstanceStartTime()
                .desc()
                .listPage(0, limit)
                .stream()
                .map(instance -> new OwnProcessResponse(
                        instance.getId(),
                        instance.getProcessDefinitionKey(),
                        names.computeIfAbsent(instance.getProcessDefinitionId(), id -> {
                            var definition = repositoryService.getProcessDefinition(id);
                            return definition.getName() == null ? definition.getKey() : definition.getName();
                        }),
                        instance.getBusinessKey(),
                        instance.getStartTime() == null ? null : instance.getStartTime().toInstant(),
                        instance.getEndTime() == null ? null : instance.getEndTime().toInstant()))
                .toList();
    }

    private TaskQuery assigned(CurrentUser user) {
        return taskService.createTaskQuery().taskTenantId(user.tenantId()).taskAssignee(user.userId());
    }
}
