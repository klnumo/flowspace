package kz.kaznu.diplom.processplatform.collab;

import kz.kaznu.diplom.processplatform.api.InvalidRequestException;
import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.notification.NotificationMessage;
import kz.kaznu.diplom.processplatform.notification.NotificationService;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.DirectoryUser;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands a task over to a colleague. The first person who delegated it stays the task owner; the colleague can
 * complete the task or return it to the owner.
 */
@Service
public class DelegationService {

    private final TaskService taskService;
    private final UserDirectory directory;
    private final CollaborationService collaboration;
    private final NotificationService notifications;
    private final AuditService auditService;

    public DelegationService(
            TaskService taskService,
            UserDirectory directory,
            CollaborationService collaboration,
            NotificationService notifications,
            AuditService auditService) {
        this.taskService = taskService;
        this.directory = directory;
        this.collaboration = collaboration;
        this.notifications = notifications;
        this.auditService = auditService;
    }

    @Transactional
    public void delegate(CurrentUser user, String taskId, String colleagueId, String comment) {
        Task task = requireAssigned(user, taskId);
        if (user.userId().equals(colleagueId)) {
            throw new InvalidRequestException("Задачу нельзя делегировать самому себе.");
        }
        DirectoryUser colleague = directory.find(user.tenantId(), colleagueId)
                .filter(DirectoryUser::canWrite)
                .orElseThrow(() -> new InvalidRequestException(
                        "Коллега не найден или не может выполнять задачи. Он должен хотя бы раз войти в систему."));
        String owner = task.getOwner() == null ? user.userId() : task.getOwner();
        // Delegating back to the owner simply ends the delegation.
        taskService.setOwner(taskId, owner.equals(colleague.userId()) ? null : owner);
        taskService.setAssignee(taskId, colleague.userId());
        finish(user, task, colleague.userId(), comment, NotificationType.TASK_DELEGATED, AuditService.TASK_DELEGATED);
    }

    /** Gives a delegated task back to its owner. */
    @Transactional
    public void giveBack(CurrentUser user, String taskId, String comment) {
        Task task = requireAssigned(user, taskId);
        String owner = task.getOwner();
        if (owner == null || owner.equals(user.userId())) {
            throw new InvalidRequestException("Эта задача не была вам делегирована.");
        }
        taskService.setAssignee(taskId, owner);
        taskService.setOwner(taskId, null);
        finish(user, task, owner, comment, NotificationType.TASK_RETURNED, AuditService.TASK_RETURNED);
    }

    private Task requireAssigned(CurrentUser user, String taskId) {
        Task task = taskService.createTaskQuery()
                .taskId(taskId)
                .taskTenantId(user.tenantId())
                .taskAssignee(user.userId())
                .singleResult();
        if (task == null) throw new ResourceNotFoundException("Assigned task");
        return task;
    }

    private void finish(
            CurrentUser user,
            Task task,
            String recipient,
            String comment,
            NotificationType type,
            String action) {
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        if (note != null) collaboration.storeComment(user, task, note);
        String message = user.displayName() + (note == null ? "" : ": " + note);
        notifications.notifyUser(user.tenantId(), recipient, new NotificationMessage(
                type, task.getName(), message, task.getId(), task.getProcessInstanceId()));
        auditService.record(user.tenantId(), user.userId(), action, AuditService.TARGET_TASK, task.getId(),
                "taskKey=" + task.getTaskDefinitionKey() + "; processInstanceId=" + task.getProcessInstanceId());
    }
}
