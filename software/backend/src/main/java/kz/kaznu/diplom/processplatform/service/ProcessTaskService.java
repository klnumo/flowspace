package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.ai.FormMetadataParser;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.api.dto.TaskPageResponse;
import kz.kaznu.diplom.processplatform.api.dto.TaskResponse;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.TaskService;
import org.flowable.common.engine.api.FlowableTaskAlreadyClaimedException;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class ProcessTaskService {

    private final TaskService taskService;
    private final RepositoryService repositoryService;
    private final FormMetadataParser formMetadataParser;
    private final AuditService auditService;

    public ProcessTaskService(
            TaskService taskService,
            RepositoryService repositoryService,
            FormMetadataParser formMetadataParser,
            AuditService auditService) {
        this.taskService = taskService;
        this.repositoryService = repositoryService;
        this.formMetadataParser = formMetadataParser;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public TaskPageResponse listAssigned(String tenantId, String subject, int page, int size) {
        return listAssigned(tenantId, subject, List.of(), page, size);
    }

    /** Tasks assigned to the user plus unclaimed tasks the user or one of their groups may take. */
    @Transactional(readOnly = true)
    public TaskPageResponse listAssigned(String tenantId, String subject, List<String> groups, int page, int size) {
        int offset = Math.multiplyExact(page, size);
        List<Task> tasks = visibleQuery(tenantId, subject, groups)
                .orderByTaskCreateTime()
                .asc()
                .listPage(offset, size + 1);
        long overdueTotal = visibleQuery(tenantId, subject, groups).taskDueBefore(new java.util.Date()).count();
        boolean hasNext = tasks.size() > size;
        Map<String, BpmnModel> models = new java.util.HashMap<>();
        List<TaskResponse> items = tasks.stream()
                .limit(size)
                .map(task -> toResponse(task, models))
                .toList();
        return new TaskPageResponse(page, size, hasNext, overdueTotal, items);
    }

    private TaskQuery visibleQuery(String tenantId, String subject, List<String> groups) {
        TaskQuery query = taskService.createTaskQuery().taskTenantId(tenantId).or()
                .taskAssignee(subject)
                .taskCandidateUser(subject);
        if (!groups.isEmpty()) query = query.taskCandidateGroupIn(groups);
        return query.endOr();
    }

    @Transactional
    public void claim(String tenantId, String subject, List<String> groups, String taskId) {
        TaskQuery query = taskService.createTaskQuery().taskId(taskId).taskTenantId(tenantId).taskUnassigned();
        query = groups.isEmpty()
                ? query.taskCandidateUser(subject)
                : query.or().taskCandidateUser(subject).taskCandidateGroupIn(groups).endOr();
        Task task = query.singleResult();
        if (task == null) {
            throw new ResourceNotFoundException("Claimable task");
        }
        try {
            taskService.claim(task.getId(), subject);
        } catch (FlowableTaskAlreadyClaimedException ex) {
            throw new ResourceNotFoundException("Claimable task");
        }
        audit(tenantId, subject, AuditService.TASK_CLAIMED, task);
    }

    @Transactional
    public void unclaim(String tenantId, String subject, String taskId) {
        Task task = taskService.createTaskQuery()
                .taskId(taskId)
                .taskTenantId(tenantId)
                .taskAssignee(subject)
                .singleResult();
        if (task == null) {
            throw new ResourceNotFoundException("Assigned task");
        }
        boolean hasCandidates = taskService.getIdentityLinksForTask(task.getId()).stream()
                .anyMatch(link -> IdentityLinkType.CANDIDATE.equals(link.getType()));
        if (!hasCandidates) {
            throw new InvalidProcessDefinitionException("The task has no candidates, so it cannot be returned.");
        }
        taskService.unclaim(task.getId());
        audit(tenantId, subject, AuditService.TASK_UNCLAIMED, task);
    }

    @Transactional
    public void completeAssigned(String tenantId, String subject, String taskId, Map<String, Object> variables) {
        Task task = taskService.createTaskQuery()
                .taskId(taskId)
                .taskTenantId(tenantId)
                .taskAssignee(subject)
                .singleResult();
        if (task == null) {
            throw new ResourceNotFoundException("Assigned task");
        }
        taskService.complete(task.getId(), variables);
        audit(tenantId, subject, AuditService.TASK_COMPLETED, task);
    }

    /** Identifiers only: task names and form values must not reach the audit log. */
    private void audit(String tenantId, String subject, String action, Task task) {
        auditService.record(
                tenantId,
                subject,
                action,
                AuditService.TARGET_TASK,
                task.getId(),
                "taskKey=" + task.getTaskDefinitionKey() + "; processInstanceId=" + task.getProcessInstanceId());
    }

    private TaskResponse toResponse(Task task, Map<String, BpmnModel> models) {
        Instant createdAt = task.getCreateTime() == null ? null : task.getCreateTime().toInstant();
        BpmnModel model = models.computeIfAbsent(
                task.getProcessDefinitionId(), repositoryService::getBpmnModel);
        FlowElement flowElement = model.getMainProcess().getFlowElement(task.getTaskDefinitionKey());
        Instant dueDate = task.getDueDate() == null ? null : task.getDueDate().toInstant();
        List<String> candidateGroups = new ArrayList<>();
        List<String> candidateUsers = new ArrayList<>();
        for (IdentityLink link : taskService.getIdentityLinksForTask(task.getId())) {
            if (!IdentityLinkType.CANDIDATE.equals(link.getType())) continue;
            if (link.getGroupId() != null) candidateGroups.add(link.getGroupId());
            if (link.getUserId() != null) candidateUsers.add(link.getUserId());
        }
        return new TaskResponse(
                task.getId(),
                task.getName(),
                task.getProcessInstanceId(),
                task.getAssignee(),
                createdAt,
                dueDate,
                dueDate != null && dueDate.isBefore(Instant.now()),
                task.getAssignee() == null,
                candidateGroups,
                candidateUsers,
                formMetadataParser.parse(flowElement == null ? null : flowElement.getDocumentation()));
    }
}
