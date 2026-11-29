package kz.kaznu.diplom.processplatform.service;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.api.dto.InstanceDiagramResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessInstanceResponse;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** BPMN of a process instance together with its current position and the path already taken. */
@Service
public class InstanceDiagramService {

    private static final String SEQUENCE_FLOW = "sequenceFlow";

    private final ProcessInstanceService processInstanceService;
    private final RepositoryService repositoryService;
    private final HistoryService historyService;

    public InstanceDiagramService(
            ProcessInstanceService processInstanceService,
            RepositoryService repositoryService,
            HistoryService historyService) {
        this.processInstanceService = processInstanceService;
        this.repositoryService = repositoryService;
        this.historyService = historyService;
    }

    @Transactional(readOnly = true)
    public InstanceDiagramResponse get(String tenantId, String subject, String instanceId) {
        // Authorization and tenant isolation: throws ResourceNotFoundException for foreign instances.
        ProcessInstanceResponse instance = processInstanceService.get(tenantId, subject, instanceId);
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId)
                .processInstanceTenantId(tenantId)
                .singleResult();
        if (historic == null) {
            throw new ResourceNotFoundException("Process instance");
        }
        // The exact definition version the instance was started with, not the latest one.
        ProcessDefinition definition = repositoryService.getProcessDefinition(historic.getProcessDefinitionId());

        boolean running = "RUNNING".equals(instance.status());
        Set<String> active = new LinkedHashSet<>();
        Set<String> completed = new LinkedHashSet<>();
        Set<String> flows = new LinkedHashSet<>();
        // At the default "audit" history level Flowable records taken sequence flows as activity instances.
        List<HistoricActivityInstance> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(instanceId)
                .orderByHistoricActivityInstanceStartTime()
                .asc()
                .list();
        for (HistoricActivityInstance activity : activities) {
            String activityId = activity.getActivityId();
            if (activityId == null) continue;
            if (SEQUENCE_FLOW.equals(activity.getActivityType())) {
                flows.add(activityId);
            } else if (activity.getEndTime() != null) {
                completed.add(activityId);
            } else if (running) {
                active.add(activityId);
            }
        }
        // In a loop an activity may be both finished earlier and active now: the current position wins.
        completed.removeAll(active);

        return new InstanceDiagramResponse(
                instanceId,
                instance.processDefinitionKey(),
                definition.getVersion(),
                instance.status(),
                readBpmnXml(definition.getId()),
                List.copyOf(active),
                List.copyOf(completed),
                List.copyOf(flows));
    }

    private String readBpmnXml(String definitionId) {
        try (InputStream stream = repositoryService.getProcessModel(definitionId)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
