package kz.kaznu.diplom.processplatform.autostep;

import kz.kaznu.diplom.processplatform.collab.AttachmentFiles;
import kz.kaznu.diplom.processplatform.notification.NotificationMessage;
import kz.kaznu.diplom.processplatform.notification.NotificationService;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.task.Attachment;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes the automatic steps of a process: checks that data is filled in, sends a notification, or generates a
 * PDF document. Runs inside the transaction that reached the step.
 */
@Component(AutoStep.BEAN)
public class AutoStepDelegate implements JavaDelegate {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]{0,63})}");
    private static final int MAX_VALUE = 200;

    // Engine services are resolved lazily: the engine configuration itself needs this bean.
    private final ObjectProvider<TaskService> taskService;
    private final ObjectProvider<HistoryService> historyService;
    private final ObjectProvider<RepositoryService> repositoryService;
    private final ObjectProvider<NotificationService> notifications;
    private final ObjectProvider<UserDirectory> directory;
    private final DocumentGenerator documents;

    public AutoStepDelegate(
            ObjectProvider<TaskService> taskService,
            ObjectProvider<HistoryService> historyService,
            ObjectProvider<RepositoryService> repositoryService,
            ObjectProvider<NotificationService> notifications,
            ObjectProvider<UserDirectory> directory,
            DocumentGenerator documents) {
        this.taskService = taskService;
        this.historyService = historyService;
        this.repositoryService = repositoryService;
        this.notifications = notifications;
        this.directory = directory;
        this.documents = documents;
    }

    @Override
    public void execute(DelegateExecution execution) {
        FlowElement step = execution.getCurrentFlowElement();
        String action = FlowableAttributes.read(step, "autoAction");
        if (action == null) throw new FlowableException("Automatic step " + step.getId() + " has no action");
        switch (action) {
            case AutoStep.CHECK -> check(execution, step);
            case AutoStep.NOTIFY -> sendNotification(execution, step);
            case AutoStep.DOCUMENT -> generateDocument(execution, step);
            default -> throw new FlowableException("Unknown automatic action: " + action);
        }
    }

    /** Sets the result variable to false and lists the names when required values are missing. */
    private void check(DelegateExecution execution, FlowElement step) {
        List<String> missing = new ArrayList<>();
        String required = FlowableAttributes.read(step, "autoRequired");
        if (required != null) {
            for (String name : required.split(",")) {
                if (name.isBlank()) continue;
                Object value = execution.getVariable(name.trim());
                if (value == null || value.toString().isBlank()) missing.add(name.trim());
            }
        }
        String result = FlowableAttributes.read(step, "autoResultVariable");
        execution.setVariable(result == null ? AutoStep.DEFAULT_RESULT_VARIABLE : result, missing.isEmpty());
        execution.setVariable("checkMessage", missing.isEmpty() ? "" : String.join(", ", missing));
    }

    private void sendNotification(DelegateExecution execution, FlowElement step) {
        String title = fill(execution, FlowableAttributes.read(step, "autoTitle"));
        if (title == null) title = step.getName() == null ? step.getId() : step.getName();
        NotificationMessage message = new NotificationMessage(NotificationType.PROCESS_MESSAGE, title,
                fill(execution, FlowableAttributes.read(step, "autoMessage")), null,
                execution.getProcessInstanceId());
        String recipient = FlowableAttributes.read(step, "autoRecipient");
        if (recipient != null && recipient.startsWith(AutoStep.GROUP_PREFIX)) {
            notifications.getObject().notifyGroup(execution.getTenantId(),
                    recipient.substring(AutoStep.GROUP_PREFIX.length()).trim(), message, null);
        } else {
            notifications.getObject().notifyUser(execution.getTenantId(), starter(execution), message);
        }
    }

    private void generateDocument(DelegateExecution execution, FlowElement step) {
        String template = FlowableAttributes.read(step, "autoDocument");
        String starter = starter(execution);
        String processName = repositoryService.getObject()
                .getProcessDefinition(execution.getProcessDefinitionId()).getName();
        DocumentGenerator.Request request = new DocumentGenerator.Request(
                template == null ? DocumentGenerator.SUMMARY : template,
                processName,
                execution.getProcessInstanceId(),
                starter == null ? null : directory.getObject().displayName(execution.getTenantId(), starter),
                new LinkedHashMap<>(execution.getVariables()),
                participants(execution));
        byte[] pdf = documents.generate(request);
        String fileName = AttachmentFiles.cleanName(documents.fileName(request));
        Attachment attachment = taskService.getObject().createAttachment(
                "application/pdf", null, execution.getProcessInstanceId(), fileName,
                AttachmentFiles.describe(true, pdf.length), new ByteArrayInputStream(pdf));
        execution.setVariable("documentAttachmentId", attachment.getId());
        notifications.getObject().notifyUser(execution.getTenantId(), starter, new NotificationMessage(
                NotificationType.DOCUMENT_READY, fileName, null, null, execution.getProcessInstanceId()));
    }

    /** Names of the people who held the user tasks of the instance, by task name. */
    private Map<String, String> participants(DelegateExecution execution) {
        Map<String, String> result = new LinkedHashMap<>();
        List<HistoricTaskInstance> tasks = historyService.getObject().createHistoricTaskInstanceQuery()
                .processInstanceId(execution.getProcessInstanceId())
                .orderByHistoricTaskInstanceStartTime()
                .asc()
                .list();
        for (HistoricTaskInstance task : tasks) {
            if (task.getAssignee() == null || task.getName() == null) continue;
            result.put(task.getName(),
                    directory.getObject().displayName(execution.getTenantId(), task.getAssignee()));
        }
        return result;
    }

    private static String starter(DelegateExecution execution) {
        // The history of a just started instance is not in the database yet, the execution entity is.
        return execution instanceof ExecutionEntity entity ? entity.getProcessInstance().getStartUserId() : null;
    }

    /** Replaces {name} with the value of the process variable, or with nothing when it is not set. */
    private static String fill(DelegateExecution execution, String text) {
        if (text == null) return null;
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            Object value = execution.getVariable(matcher.group(1));
            // An optional field that was left empty disappears from the text.
            String replacement = value == null ? "" : value.toString();
            if (replacement.length() > MAX_VALUE) replacement = replacement.substring(0, MAX_VALUE) + "…";
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        return matcher.appendTail(result).toString();
    }
}
