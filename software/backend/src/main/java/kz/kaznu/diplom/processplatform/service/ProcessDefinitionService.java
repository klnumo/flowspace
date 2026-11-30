package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException;
import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.api.dto.ProcessDefinitionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessVersionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessVersionXmlResponse;
import kz.kaznu.diplom.processplatform.ai.FormMetadataParser;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.autostep.BpmnDeploymentValidator;
import kz.kaznu.diplom.processplatform.billing.BillingService;
import org.flowable.engine.RepositoryService;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
public class ProcessDefinitionService {

    private final RepositoryService repositoryService;
    private final FormMetadataParser formMetadataParser;

    private final AuditService auditService;

    private final BpmnDeploymentValidator deploymentValidator;
    private final BillingService billingService;

    public ProcessDefinitionService(
            RepositoryService repositoryService,
            FormMetadataParser formMetadataParser,
            AuditService auditService,
            BpmnDeploymentValidator deploymentValidator,
            BillingService billingService) {
        this.deploymentValidator = deploymentValidator;
        this.billingService = billingService;
        this.repositoryService = repositoryService;
        this.formMetadataParser = formMetadataParser;
        this.auditService = auditService;
    }

    @Transactional
    public ProcessDefinitionResponse deploy(String tenantId, DeployProcessRequest request) {
        deploymentValidator.validate(request.bpmnXml());
        billingService.requireProcessSlot(tenantId, request.processKey());
        Deployment deployment = repositoryService.createDeployment()
                .name(request.name())
                .tenantId(tenantId)
                .addString(request.processKey() + ".bpmn20.xml", request.bpmnXml())
                .deploy();

        List<ProcessDefinition> definitions = repositoryService.createProcessDefinitionQuery()
                .deploymentId(deployment.getId())
                .processDefinitionTenantId(tenantId)
                .list();

        if (definitions.size() != 1 || !Objects.equals(definitions.get(0).getKey(), request.processKey())) {
            throw new InvalidProcessDefinitionException(
                    "The BPMN deployment must contain one process whose id matches processKey.");
        }
        validateDueDates(repositoryService.getBpmnModel(definitions.get(0).getId()));
        ProcessDefinition deployed = definitions.get(0);
        auditService.record(
                tenantId,
                null,
                deployed.getVersion() > 1 ? AuditService.PROCESS_UPDATED : AuditService.PROCESS_PUBLISHED,
                AuditService.TARGET_PROCESS_DEFINITION,
                deployed.getKey(),
                "version=" + deployed.getVersion());
        return toResponse(deployed);
    }

    private static final java.util.regex.Pattern ISO_DURATION =
            java.util.regex.Pattern.compile("^P(?=\\d|T\\d)(\\d{1,4}D)?(T(?=\\d)(\\d{1,5}H)?(\\d{1,5}M)?)?$");

    /** SLA values must be ISO 8601 durations or dates; anything else would fail when the task is created. */
    private static void validateDueDates(BpmnModel model) {
        for (org.flowable.bpmn.model.UserTask task
                : model.getMainProcess().findFlowElementsOfType(org.flowable.bpmn.model.UserTask.class)) {
            String dueDate = task.getDueDate();
            if (dueDate == null || dueDate.isBlank() || isValidDueDate(dueDate.trim())) continue;
            throw new InvalidProcessDefinitionException("Задача «" + (task.getName() == null ? task.getId() : task.getName())
                    + "»: неверный срок (SLA) «" + dueDate + "». Используйте ISO 8601: PT8H, P2D или дату 2026-12-31T18:00:00.");
        }
    }

    private static boolean isValidDueDate(String value) {
        if (ISO_DURATION.matcher(value).matches()) return true;
        for (java.util.function.Consumer<String> parser : List.<java.util.function.Consumer<String>>of(
                java.time.OffsetDateTime::parse, java.time.LocalDateTime::parse, java.time.LocalDate::parse)) {
            try {
                parser.accept(value);
                return true;
            } catch (java.time.format.DateTimeParseException ignored) {
                // try the next format
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public List<ProcessDefinitionResponse> list(String tenantId) {
        return repositoryService.createProcessDefinitionQuery()
                .processDefinitionTenantId(tenantId)
                .latestVersion()
                .list()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /** All deployed versions of a process in the tenant, newest first. */
    @Transactional(readOnly = true)
    public List<ProcessVersionResponse> versions(String tenantId, String processKey) {
        List<ProcessDefinition> definitions = repositoryService.createProcessDefinitionQuery()
                .processDefinitionTenantId(tenantId)
                .processDefinitionKey(processKey)
                .orderByProcessDefinitionVersion()
                .desc()
                .list();
        if (definitions.isEmpty()) throw new ResourceNotFoundException("Process definition");
        return definitions.stream().map(definition -> {
            Deployment deployment = repositoryService.createDeploymentQuery()
                    .deploymentId(definition.getDeploymentId())
                    .singleResult();
            Instant deployedAt = deployment == null || deployment.getDeploymentTime() == null
                    ? null : deployment.getDeploymentTime().toInstant();
            return new ProcessVersionResponse(
                    definition.getId(), definition.getKey(), definition.getName(), definition.getVersion(), deployedAt);
        }).toList();
    }

    @Transactional(readOnly = true)
    public ProcessVersionXmlResponse versionXml(String tenantId, String processKey, int version) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionTenantId(tenantId)
                .processDefinitionKey(processKey)
                .processDefinitionVersion(version)
                .singleResult();
        if (definition == null) throw new ResourceNotFoundException("Process definition version");
        try (InputStream stream = repositoryService.getProcessModel(definition.getId())) {
            return new ProcessVersionXmlResponse(
                    definition.getKey(), definition.getVersion(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private ProcessDefinitionResponse toResponse(ProcessDefinition definition) {
        BpmnModel model = repositoryService.getBpmnModel(definition.getId());
        return new ProcessDefinitionResponse(
                definition.getId(),
                definition.getKey(),
                definition.getName(),
                definition.getVersion(),
                definition.getTenantId(),
                formMetadataParser.parse(model.getMainProcess().getDocumentation()));
    }
}
