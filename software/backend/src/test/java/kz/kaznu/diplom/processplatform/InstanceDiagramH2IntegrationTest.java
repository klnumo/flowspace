package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.InstanceDiagramResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.service.InstanceDiagramService;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:instance-diagram-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class InstanceDiagramH2IntegrationTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="urn:test">
              <process id="diagramFlow" name="Diagram" isExecutable="true">
                <startEvent id="start"/>
                <userTask id="review" name="Review" flowable:assignee="reviewer"/>
                <exclusiveGateway id="decision" default="toRejected"/>
                <endEvent id="approved"/>
                <endEvent id="rejected"/>
                <sequenceFlow id="toReview" sourceRef="start" targetRef="review"/>
                <sequenceFlow id="toDecision" sourceRef="review" targetRef="decision"/>
                <sequenceFlow id="toApproved" sourceRef="decision" targetRef="approved">
                  <conditionExpression xsi:type="tFormalExpression">${ok}</conditionExpression>
                </sequenceFlow>
                <sequenceFlow id="toRejected" sourceRef="decision" targetRef="rejected"/>
              </process>
            </definitions>
            """;

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired
    ProcessDefinitionService definitionService;

    @Autowired
    ProcessInstanceService instanceService;

    @Autowired
    ProcessTaskService taskService;

    @Autowired
    InstanceDiagramService diagramService;

    @Test
    void showsCurrentPositionAndTakenPathOnlyToParticipantsOfTheTenant() {
        definitionService.deploy("tenant-d", new DeployProcessRequest("diagramFlow", "Diagram", BPMN));
        var started = instanceService.start(
                "tenant-d", "initiator", "diagramFlow", new StartProcessRequest(null, Map.of()));
        // A newer version must not replace the diagram of an already started instance.
        definitionService.deploy("tenant-d", new DeployProcessRequest("diagramFlow", "Diagram v2", BPMN));

        InstanceDiagramResponse running = diagramService.get("tenant-d", "initiator", started.id());
        assertEquals("RUNNING", running.status());
        assertEquals("diagramFlow", running.processDefinitionKey());
        assertEquals(1, running.version());
        assertTrue(running.bpmnXml().contains("diagramFlow"));
        assertEquals(List.of("review"), running.activeActivityIds());
        assertEquals(List.of("start"), running.completedActivityIds());
        assertEquals(List.of("toReview"), running.completedFlowIds());

        assertThrows(ResourceNotFoundException.class,
                () -> diagramService.get("tenant-d", "unrelated-user", started.id()));
        assertThrows(ResourceNotFoundException.class,
                () -> diagramService.get("tenant-other", "initiator", started.id()));

        var task = taskService.listAssigned("tenant-d", "reviewer", 0, 20).items().get(0);
        taskService.completeAssigned("tenant-d", "reviewer", task.id(), Map.of("ok", true));

        InstanceDiagramResponse completed = diagramService.get("tenant-d", "initiator", started.id());
        assertEquals("COMPLETED", completed.status());
        assertTrue(completed.activeActivityIds().isEmpty());
        assertEquals(Set.of("start", "review", "decision", "approved"),
                Set.copyOf(completed.completedActivityIds()));
        assertEquals(Set.of("toReview", "toDecision", "toApproved"),
                Set.copyOf(completed.completedFlowIds()));
        assertThrows(ResourceNotFoundException.class,
                () -> diagramService.get("tenant-other", "reviewer", started.id()));
    }
}
