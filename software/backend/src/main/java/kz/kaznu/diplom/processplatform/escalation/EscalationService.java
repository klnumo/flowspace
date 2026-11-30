package kz.kaznu.diplom.processplatform.escalation;

import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.autostep.FlowableAttributes;
import kz.kaznu.diplom.processplatform.notification.NotificationMessage;
import kz.kaznu.diplom.processplatform.notification.NotificationService;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * Handles overdue user tasks of all tenants. Every overdue task gets one reminder. A task whose BPMN element has
 * {@code flowable:escalationUser} or {@code flowable:escalationGroup} is escalated once, {@code flowable:escalateAfter}
 * (ISO 8601 duration, default immediately) after its deadline: it is reassigned to that user, or released and
 * opened to that group.
 */
@Service
public class EscalationService {

    private static final Logger LOG = LoggerFactory.getLogger(EscalationService.class);
    private static final int PAGE = 200;
    private static final String ACTOR = "system";

    private final TaskService taskService;
    private final RepositoryService repositoryService;
    private final NotificationService notifications;
    private final AuditService auditService;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public EscalationService(
            TaskService taskService,
            RepositoryService repositoryService,
            NotificationService notifications,
            AuditService auditService,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager) {
        this.taskService = taskService;
        this.repositoryService = repositoryService;
        this.notifications = notifications;
        this.auditService = auditService;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Processes every task that is overdue at {@code now}; each task in its own transaction. */
    public void run(Instant now) {
        for (int offset = 0; ; offset += PAGE) {
            List<Task> tasks = taskService.createTaskQuery()
                    .taskDueBefore(Date.from(now))
                    .active()
                    .orderByTaskId()
                    .asc()
                    .listPage(offset, PAGE);
            for (Task task : tasks) {
                if (task.getTenantId() == null || task.getTenantId().isBlank()) continue;
                try {
                    transaction.executeWithoutResult(status -> process(task.getId(), now));
                } catch (RuntimeException exception) {
                    // Another instance or the user may have changed the task meanwhile; the next run retries.
                    LOG.warn("SLA handling of task {} failed: {}", task.getId(), exception.getClass().getSimpleName());
                }
            }
            if (tasks.size() < PAGE) return;
        }
    }

    private void process(String taskId, Instant now) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null || task.getDueDate() == null) return;
        remind(task, now);
        escalate(task, now);
    }

    private void remind(Task task, Instant now) {
        Integer known = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_task_sla WHERE task_id = ?", Integer.class, task.getId());
        if (known != null && known > 0) return;
        try {
            jdbc.update("INSERT INTO app_task_sla (task_id, tenant_id, reminded_at) VALUES (?, ?, ?)",
                    task.getId(), task.getTenantId(),
                    now.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC));
        } catch (DuplicateKeyException anotherInstance) {
            throw new IllegalStateException("Reminder already claimed", anotherInstance);
        }
        notifyCurrentOwners(task, message(task, NotificationType.TASK_OVERDUE));
    }

    private void escalate(Task task, Instant now) {
        BpmnModel model = repositoryService.getBpmnModel(task.getProcessDefinitionId());
        FlowElement element = model.getMainProcess().getFlowElement(task.getTaskDefinitionKey(), true);
        String user = FlowableAttributes.read(element, "escalationUser");
        String group = FlowableAttributes.read(element, "escalationGroup");
        if (user == null && group == null) return;
        String after = FlowableAttributes.read(element, "escalateAfter");
        Instant moment = task.getDueDate().toInstant().plus(after == null ? Duration.ZERO : Duration.parse(after));
        if (now.isBefore(moment)) return;
        int claimed = jdbc.update(
                "UPDATE app_task_sla SET escalated_at = ? WHERE task_id = ? AND escalated_at IS NULL",
                now.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC), task.getId());
        if (claimed == 0) return;

        String previous = task.getAssignee();
        NotificationMessage message = message(task, NotificationType.TASK_ESCALATED);
        // An escalated task is no longer a delegation that could be returned.
        if (task.getOwner() != null) taskService.setOwner(task.getId(), null);
        if (user != null) {
            taskService.setAssignee(task.getId(), user);
            notifications.notifyUser(task.getTenantId(), user, message);
        } else {
            taskService.addCandidateGroup(task.getId(), group);
            if (previous != null) taskService.setAssignee(task.getId(), null);
            notifications.notifyGroup(task.getTenantId(), group, message, previous);
        }
        if (previous != null && !previous.equals(user)) {
            notifications.notifyUser(task.getTenantId(), previous, message);
        }
        auditService.record(task.getTenantId(), ACTOR, AuditService.TASK_ESCALATED, AuditService.TARGET_TASK,
                task.getId(), "taskKey=" + task.getTaskDefinitionKey()
                        + "; processInstanceId=" + task.getProcessInstanceId());
    }

    /** The assignee, or all candidates when nobody has taken the task. */
    private void notifyCurrentOwners(Task task, NotificationMessage message) {
        if (task.getAssignee() != null) {
            notifications.notifyUser(task.getTenantId(), task.getAssignee(), message);
            return;
        }
        for (IdentityLink link : taskService.getIdentityLinksForTask(task.getId())) {
            if (!IdentityLinkType.CANDIDATE.equals(link.getType())) continue;
            if (link.getUserId() != null) {
                notifications.notifyUser(task.getTenantId(), link.getUserId(), message);
            } else {
                notifications.notifyGroup(task.getTenantId(), link.getGroupId(), message, null);
            }
        }
    }

    private static NotificationMessage message(Task task, NotificationType type) {
        String name = task.getName() == null ? task.getTaskDefinitionKey() : task.getName();
        return new NotificationMessage(type, name, null, task.getId(), task.getProcessInstanceId());
    }

    /** Which of the given tasks have already been escalated. */
    public Set<String> escalated(List<String> taskIds) {
        if (taskIds.isEmpty()) return Set.of();
        String placeholders = String.join(", ", java.util.Collections.nCopies(taskIds.size(), "?"));
        return new java.util.HashSet<>(jdbc.queryForList(
                "SELECT task_id FROM app_task_sla WHERE escalated_at IS NOT NULL AND task_id IN (" + placeholders + ")",
                String.class, taskIds.toArray()));
    }
}
