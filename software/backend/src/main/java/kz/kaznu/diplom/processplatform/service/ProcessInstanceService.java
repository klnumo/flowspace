package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.api.dto.ProcessInstanceResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import org.flowable.engine.HistoryService;
import org.flowable.engine.IdentityService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProcessInstanceService {

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final HistoryService historyService;
    private final IdentityService identityService;
    private final TaskService taskService;
    private final AuditService auditService;

    public ProcessInstanceService(
            RepositoryService repositoryService,
            RuntimeService runtimeService,
            HistoryService historyService,
            IdentityService identityService,
            TaskService taskService,
            AuditService auditService) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.historyService = historyService;
        this.identityService = identityService;
        this.taskService = taskService;
        this.auditService = auditService;
    }

    @Transactional
    public ProcessInstanceResponse start(
            String tenantId,
            String subject,
            String processKey,
            StartProcessRequest request) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey(processKey)
                .processDefinitionTenantId(tenantId)
                .latestVersion()
                .singleResult();
        if (definition == null) {
            throw new ResourceNotFoundException("Process definition");
        }

        ProcessInstance instance;
        identityService.setAuthenticatedUserId(subject);
        try {
            instance = runtimeService.startProcessInstanceById(
                    definition.getId(),
                    request.businessKey(),
                    request.variablesOrEmpty());
        } finally {
            identityService.setAuthenticatedUserId(null);
        }
        auditService.record(
                tenantId,
                subject,
                AuditService.INSTANCE_STARTED,
                AuditService.TARGET_PROCESS_INSTANCE,
                instance.getId(),
                "processKey=" + definition.getKey() + "; version=" + definition.getVersion());
        boolean stillRunning = runtimeService.createProcessInstanceQuery()
                .processInstanceId(instance.getId())
                .processInstanceTenantId(tenantId)
                .singleResult() != null;
        return new ProcessInstanceResponse(
                instance.getId(),
                instance.getProcessDefinitionKey(),
                instance.getBusinessKey(),
                tenantId,
                stillRunning ? "RUNNING" : "COMPLETED");
    }

    @Transactional(readOnly = true)
    public ProcessInstanceResponse get(String tenantId, String subject, String instanceId) {
        ProcessInstance running = runtimeService.createProcessInstanceQuery()
                .processInstanceId(instanceId)
                .processInstanceTenantId(tenantId)
                .singleResult();
        if (running != null) {
            if (!canViewRunningInstance(tenantId, subject, running.getId(), running.getStartUserId())) {
                throw new ResourceNotFoundException("Process instance");
            }
            return new ProcessInstanceResponse(
                    running.getId(),
                    running.getProcessDefinitionKey(),
                    running.getBusinessKey(),
                    tenantId,
                    "RUNNING");
        }

        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId)
                .processInstanceTenantId(tenantId)
                .singleResult();
        if (historic == null || !canViewHistoricInstance(tenantId, subject, historic)) {
            throw new ResourceNotFoundException("Process instance");
        }
        return new ProcessInstanceResponse(
                historic.getId(),
                historic.getProcessDefinitionKey(),
                historic.getBusinessKey(),
                tenantId,
                "COMPLETED");
    }

    private boolean canViewRunningInstance(
            String tenantId,
            String subject,
            String instanceId,
            String startUserId) {
        if (subject.equals(startUserId)) {
            return true;
        }
        return taskService.createTaskQuery()
                .processInstanceId(instanceId)
                .taskTenantId(tenantId)
                .taskAssignee(subject)
                .count() > 0
                // Whoever delegated a task keeps following the process.
                || taskService.createTaskQuery()
                .processInstanceId(instanceId)
                .taskTenantId(tenantId)
                .taskOwner(subject)
                .count() > 0;
    }

    private boolean canViewHistoricInstance(
            String tenantId,
            String subject,
            HistoricProcessInstance historic) {
        if (subject.equals(historic.getStartUserId())) {
            return true;
        }
        return historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(historic.getId())
                .taskTenantId(tenantId)
                .taskAssignee(subject)
                .count() > 0
                || historyService.createHistoricTaskInstanceQuery()
                .processInstanceId(historic.getId())
                .taskTenantId(tenantId)
                .taskOwner(subject)
                .count() > 0;
    }
}
