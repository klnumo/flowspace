package kz.kaznu.diplom.processplatform.notification;

import jakarta.annotation.PostConstruct;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.engine.RuntimeService;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.task.service.delegate.DelegateTask;
import org.springframework.stereotype.Component;

/** Tells the assignee or the candidates about every task the engine creates. */
@Component
public class TaskCreatedListener implements FlowableEventListener {

    private final RuntimeService runtimeService;
    private final NotificationService notifications;

    public TaskCreatedListener(RuntimeService runtimeService, NotificationService notifications) {
        this.runtimeService = runtimeService;
        this.notifications = notifications;
    }

    @PostConstruct
    void register() {
        runtimeService.addEventListener(this, FlowableEngineEventType.TASK_CREATED);
    }

    @Override
    public void onEvent(FlowableEvent event) {
        if (!(event instanceof FlowableEntityEvent entityEvent)
                || !(entityEvent.getEntity() instanceof DelegateTask task)) {
            return;
        }
        String tenantId = task.getTenantId();
        if (tenantId == null || tenantId.isBlank()) return;
        String name = task.getName() == null ? task.getTaskDefinitionKey() : task.getName();
        if (task.getAssignee() != null) {
            notifications.notifyUser(tenantId, task.getAssignee(), new NotificationMessage(
                    NotificationType.TASK_ASSIGNED, name, null, task.getId(), task.getProcessInstanceId()));
            return;
        }
        NotificationMessage message = new NotificationMessage(
                NotificationType.TASK_AVAILABLE, name, null, task.getId(), task.getProcessInstanceId());
        for (IdentityLink candidate : task.getCandidates()) {
            if (candidate.getUserId() != null) {
                notifications.notifyUser(tenantId, candidate.getUserId(), message);
            } else {
                notifications.notifyGroup(tenantId, candidate.getGroupId(), message, null);
            }
        }
    }

    /** A notification must never stop the process itself. */
    @Override
    public boolean isFailOnException() {
        return false;
    }

    @Override
    public boolean isFireOnTransactionLifecycleEvent() {
        return false;
    }

    @Override
    public String getOnTransaction() {
        return null;
    }
}
