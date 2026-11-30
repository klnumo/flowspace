package kz.kaznu.diplom.processplatform.collab;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.springframework.stereotype.Component;

/**
 * Who may see the discussion and the files of a task or process instance: the person who started the process,
 * everybody who was assignee or owner of one of its tasks, and the candidates of a still unclaimed task.
 * Everything else answers 404, so identifiers of other users or tenants reveal nothing.
 */
@Component
public class TaskAccess {

    private final TaskService taskService;
    private final HistoryService historyService;

    public TaskAccess(TaskService taskService, HistoryService historyService) {
        this.taskService = taskService;
        this.historyService = historyService;
    }

    public Task requireTask(CurrentUser user, String taskId) {
        Task task = taskService.createTaskQuery().taskId(taskId).taskTenantId(user.tenantId()).singleResult();
        if (task == null || !(user.userId().equals(task.getAssignee())
                || user.userId().equals(task.getOwner())
                || (task.getAssignee() == null && isCandidate(user, task))
                || isStarter(user, task.getProcessInstanceId()))) {
            throw new ResourceNotFoundException("Task");
        }
        return task;
    }

    public HistoricProcessInstance requireInstance(CurrentUser user, String instanceId) {
        HistoricProcessInstance instance = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId)
                .processInstanceTenantId(user.tenantId())
                .singleResult();
        if (instance == null || !(user.userId().equals(instance.getStartUserId())
                || participated(user, instanceId)
                || canClaimTaskIn(user, instanceId))) {
            throw new ResourceNotFoundException("Process instance");
        }
        return instance;
    }

    private boolean isStarter(CurrentUser user, String instanceId) {
        return historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId)
                .processInstanceTenantId(user.tenantId())
                .startedBy(user.userId())
                .count() > 0;
    }

    private boolean participated(CurrentUser user, String instanceId) {
        return historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(instanceId)
                .taskTenantId(user.tenantId())
                .taskAssignee(user.userId())
                .count() > 0
                || historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(instanceId)
                .taskTenantId(user.tenantId())
                .taskOwner(user.userId())
                .count() > 0;
    }

    private boolean canClaimTaskIn(CurrentUser user, String instanceId) {
        TaskQuery query = taskService.createTaskQuery()
                .processInstanceId(instanceId)
                .taskTenantId(user.tenantId())
                .taskUnassigned();
        query = user.groups().isEmpty()
                ? query.taskCandidateUser(user.userId())
                : query.or().taskCandidateUser(user.userId()).taskCandidateGroupIn(user.groups()).endOr();
        return query.count() > 0;
    }

    private boolean isCandidate(CurrentUser user, Task task) {
        return taskService.getIdentityLinksForTask(task.getId()).stream()
                .filter(link -> IdentityLinkType.CANDIDATE.equals(link.getType()))
                .anyMatch(link -> user.userId().equals(link.getUserId())
                        || (link.getGroupId() != null && user.groups().contains(link.getGroupId())));
    }
}
