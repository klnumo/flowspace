package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.ai.FormMetadataParser;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.escalation.EscalationService;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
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
import java.util.Set;

@Service
public class ProcessTaskService {

    private final TaskService taskService;
    private final RepositoryService repositoryService;
    private final FormMetadataParser formMetadataParser;
    private final AuditService auditService;

    private final UserDirectory userDirectory;
    private final EscalationService escalationService;

    public ProcessTaskService(
            TaskService taskService,
            RepositoryService repositoryService,
            FormMetadataParser formMetadataParser,
            AuditService auditService,
            UserDirectory userDirectory,
            EscalationService escalationService) {
        this.userDirectory = userDirectory;
        this.escalationService = escalationService;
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
        return listAssigned(tenantId, subject, groups, null, page, size);
    }

    /**
     * Same list narrowed by {@code search} over all pages: part of the task name (case-insensitive) or the exact
     * task / process instance id. {@code overdueTotal} always counts every visible task, regardless of the search.
     */
    @Transactional(readOnly = true)
    public TaskPageResponse listAssigned(
            String tenantId, String subject, List<String> groups, String search, int page, int size) {
        int offset = Math.multiplyExact(page, size);
        TaskQuery query = visibleQuery(tenantId, subject, groups);
        if (search != null && !search.isBlank()) {
            // A second or() block is AND-ed with the visibility block, so the search never widens access.
            String text = search.trim();
            query = query.or()
                    .taskNameLikeIgnoreCase("%" + escapeLike(text) + "%")
                    .taskId(text)
                    .processInstanceId(text)
                    .endOr();
        }
        List<Task> tasks = query
                .orderByTaskCreateTime()
                .asc()
                .listPage(offset, size + 1);
        long overdueTotal = visibleQuery(tenantId, subject, groups).taskDueBefore(new java.util.Date()).count();
        boolean hasNext = tasks.size() > size;
        Map<String, BpmnModel> models = new java.util.HashMap<>();
        Set<String> escalated = escalationService.escalated(tasks.stream().limit(size).map(Task::getId).toList());
        List<TaskResponse> items = tasks.stream()
                .limit(size)
                .map(task -> toResponse(task, models, escalated.contains(task.getId())))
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

    /** Flowable appends an ESCAPE '\' clause to LIKE, so user input is matched literally. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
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
        // A task returned to the group is no longer delegated.
        if (task.getOwner() != null) taskService.setOwner(task.getId(), null);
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

    private TaskResponse toResponse(Task task, Map<String, BpmnModel> models, boolean escalated) {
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
                task.getOwner(),
                userDirectory.displayName(task.getTenantId(), task.getOwner()),
                escalated,
                createdAt,
                dueDate,
                dueDate != null && dueDate.isBefore(Instant.now()),
                task.getAssignee() == null,
                candidateGroups,
                candidateUsers,
                formMetadataParser.parse(flowElement == null ? null : flowElement.getDocumentation()));
    }
}
