package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessDefinitionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessInstanceResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskPageResponse;
import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.ai.ProcessDslToBpmnTransformer;
import kz.kaznu.diplom.processplatform.ai.ProcessDslValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import kz.kaznu.diplom.processplatform.service.ProcessAnalyticsService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-platform-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class ProcessExecutionH2IntegrationTest {

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired
    ProcessDefinitionService definitionService;

    @Autowired
    ProcessInstanceService instanceService;

    @Autowired
    ProcessTaskService taskService;

    @Autowired
    ProcessAnalyticsService analyticsService;

    @Test
    void executesTenantScopedApprovalFlow() throws Exception {
        ClassPathResource bpmnResource = new ClassPathResource("processes/approval-example.bpmn20.xml");
        String bpmnXml;
        try (var inputStream = bpmnResource.getInputStream()) {
            bpmnXml = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }

        ProcessDefinitionResponse deployed = definitionService.deploy(
                "tenant-a",
                new DeployProcessRequest("approvalExample", "Approval example", bpmnXml));
        assertEquals("tenant-a", deployed.tenantId());
        assertEquals("requestDescription", deployed.startFormFields().get(0).id());
        assertEquals(1, definitionService.list("tenant-a").size());
        assertTrue(definitionService.list("tenant-b").isEmpty());

        ProcessInstanceResponse started = instanceService.start(
                "tenant-a",
                "initiator",
                "approvalExample",
                new StartProcessRequest("case-1", Map.of("requestDescription", "Test request")));
        assertEquals("RUNNING", started.status());
        assertThrows(
                ResourceNotFoundException.class,
                () -> instanceService.get("tenant-a", "unrelated-user", started.id()));
        assertThrows(
                ResourceNotFoundException.class,
                () -> instanceService.get("tenant-b", "initiator", started.id()));
        assertEquals("RUNNING", instanceService.get("tenant-a", "reviewer", started.id()).status());

        TaskPageResponse tasks = taskService.listAssigned("tenant-a", "reviewer", 0, 20);
        assertEquals(1, tasks.items().size());
        assertEquals("reviewComment", tasks.items().get(0).formFields().get(0).id());
        assertTrue(taskService.listAssigned("tenant-b", "reviewer", 0, 20).items().isEmpty());
        assertThrows(
                ResourceNotFoundException.class,
                () -> taskService.completeAssigned("tenant-b", "reviewer", tasks.items().get(0).id(), Map.of()));
        taskService.completeAssigned("tenant-a", "reviewer", tasks.items().get(0).id(), Map.of());

        assertEquals("COMPLETED", instanceService.get("tenant-a", "initiator", started.id()).status());
        assertEquals("COMPLETED", instanceService.get("tenant-a", "reviewer", started.id()).status());

        var analytics = analyticsService.summarize("tenant-a", 30, java.time.Instant.now());
        assertEquals(1, analytics.tasks().size());
        assertEquals("approvalExample", analytics.tasks().get(0).processDefinitionKey());
        assertEquals(1, analytics.tasks().get(0).completedCount());
        assertTrue(analytics.tasks().get(0).medianDurationSeconds() >= 0);
        assertTrue(analyticsService.summarize("tenant-b", 30, java.time.Instant.now()).tasks().isEmpty());
    }

    @Test
    void generatedBpmnAssignsTasksToStarter() throws Exception {
        var dsl = new ProcessDslValidator(new ObjectMapper()).validate("""
                {"schemaVersion":"1.0","process":{"key":"genFlow","name":"Gen","version":1},
                 "roles":[{"id":"manager","name":"Менеджер"}],"fields":[],
                 "elements":[{"id":"start","type":"startEvent","name":"S"},
                   {"id":"review","type":"userTask","name":"Проверить","roleRef":"manager"},
                   {"id":"end","type":"endEvent","name":"E"}],
                 "flows":[{"id":"f1","sourceRef":"start","targetRef":"review"},
                          {"id":"f2","sourceRef":"review","targetRef":"end"}]}
                """);
        String xml = new ProcessDslToBpmnTransformer().transform(dsl);
        definitionService.deploy("tenant-g", new DeployProcessRequest("genFlow", "Gen", xml));
        instanceService.start("tenant-g", "alice", "genFlow", new StartProcessRequest(null, Map.of()));

        TaskPageResponse tasks = taskService.listAssigned("tenant-g", "alice", 0, 20);
        assertEquals(1, tasks.items().size());
        assertEquals("alice", tasks.items().get(0).assignee());
        assertTrue(taskService.listAssigned("tenant-g", "bob", 0, 20).items().isEmpty());
    }

    @Test
    void candidateGroupTasksCanBeClaimedAndCarryDueDate() throws Exception {
        var dsl = new ProcessDslValidator(new ObjectMapper()).validate("""
                {"schemaVersion":"1.0","process":{"key":"groupFlow","name":"Group","version":1},
                 "roles":[{"id":"rev","name":"Проверяющие","candidateGroup":"reviewers"}],"fields":[],
                 "elements":[{"id":"start","type":"startEvent","name":"S"},
                   {"id":"review","type":"userTask","name":"Проверить","roleRef":"rev","dueIn":"PT1H"},
                   {"id":"end","type":"endEvent","name":"E"}],
                 "flows":[{"id":"f1","sourceRef":"start","targetRef":"review"},
                          {"id":"f2","sourceRef":"review","targetRef":"end"}]}
                """);
        String xml = new ProcessDslToBpmnTransformer().transform(dsl);
        definitionService.deploy("tenant-c", new DeployProcessRequest("groupFlow", "Group", xml));
        instanceService.start("tenant-c", "alice", "groupFlow", new StartProcessRequest(null, Map.of()));

        assertTrue(taskService.listAssigned("tenant-c", "alice", List.of(), 0, 20).items().isEmpty());
        assertTrue(taskService.listAssigned("tenant-c", "bob", List.of("other"), 0, 20).items().isEmpty());
        var visible = taskService.listAssigned("tenant-c", "bob", List.of("reviewers"), 0, 20).items();
        assertEquals(1, visible.size());
        var task = visible.get(0);
        assertTrue(task.claimable());
        assertEquals(List.of("reviewers"), task.candidateGroups());
        assertNotNull(task.dueDate());
        assertFalse(task.overdue());
        assertTrue(task.dueDate().isAfter(java.time.Instant.now()));

        assertThrows(ResourceNotFoundException.class,
                () -> taskService.claim("tenant-c", "eve", List.of("other"), task.id()));
        assertThrows(ResourceNotFoundException.class,
                () -> taskService.claim("tenant-x", "bob", List.of("reviewers"), task.id()));
        taskService.claim("tenant-c", "bob", List.of("reviewers"), task.id());
        // Claimed: only bob sees it, nobody else can claim or complete it.
        assertTrue(taskService.listAssigned("tenant-c", "carol", List.of("reviewers"), 0, 20).items().isEmpty());
        assertThrows(ResourceNotFoundException.class,
                () -> taskService.claim("tenant-c", "carol", List.of("reviewers"), task.id()));
        assertThrows(ResourceNotFoundException.class,
                () -> taskService.completeAssigned("tenant-c", "carol", task.id(), Map.of()));
        var mine = taskService.listAssigned("tenant-c", "bob", List.of("reviewers"), 0, 20).items();
        assertEquals(1, mine.size());
        assertFalse(mine.get(0).claimable());

        taskService.unclaim("tenant-c", "bob", task.id());
        assertTrue(taskService.listAssigned("tenant-c", "carol", List.of("reviewers"), 0, 20).items().get(0).claimable());
        taskService.claim("tenant-c", "carol", List.of("reviewers"), task.id());
        taskService.completeAssigned("tenant-c", "carol", task.id(), Map.of());
    }

    @Test
    void listsVersionsAndReturnsXmlPerTenant() throws Exception {
        String bpmn;
        try (var in = new ClassPathResource("processes/approval-example.bpmn20.xml").getInputStream()) {
            bpmn = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        definitionService.deploy("tenant-v", new DeployProcessRequest("approvalExample", "v1", bpmn));
        definitionService.deploy("tenant-v", new DeployProcessRequest("approvalExample", "v2", bpmn));
        var versions = definitionService.versions("tenant-v", "approvalExample");
        assertEquals(2, versions.size());
        assertEquals(2, versions.get(0).version());
        assertNotNull(versions.get(0).deployedAt());
        assertTrue(definitionService.versionXml("tenant-v", "approvalExample", 1).bpmnXml().contains("reviewTask"));
        assertThrows(ResourceNotFoundException.class, () -> definitionService.versions("tenant-other", "approvalExample"));
        assertThrows(ResourceNotFoundException.class,
                () -> definitionService.versionXml("tenant-other", "approvalExample", 1));
    }

    @Test
    void rejectsInvalidDueDateAndCountsOverdueTasks() throws Exception {
        String template = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn"
                             targetNamespace="urn:test">
                  <process id="slaFlow" name="SLA" isExecutable="true">
                    <startEvent id="s"/>
                    <userTask id="t" name="Task" flowable:candidateGroups="reviewers" flowable:dueDate="%s"/>
                    <endEvent id="e"/>
                    <sequenceFlow id="f1" sourceRef="s" targetRef="t"/>
                    <sequenceFlow id="f2" sourceRef="t" targetRef="e"/>
                  </process>
                </definitions>
                """;
        var ex = assertThrows(kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException.class,
                () -> definitionService.deploy("tenant-s", new DeployProcessRequest("slaFlow", "SLA", template.formatted("завтра"))));
        assertTrue(ex.getMessage().contains("ISO 8601"));
        assertThrows(kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException.class,
                () -> definitionService.deploy("tenant-s", new DeployProcessRequest("slaFlow", "SLA", template.formatted("${1+1}"))));
        assertTrue(definitionService.list("tenant-s").isEmpty());

        definitionService.deploy("tenant-s", new DeployProcessRequest("slaFlow", "SLA", template.formatted("2020-01-01T00:00:00")));
        instanceService.start("tenant-s", "alice", "slaFlow", new StartProcessRequest(null, Map.of()));
        var page = taskService.listAssigned("tenant-s", "bob", List.of("reviewers"), 0, 20);
        assertEquals(1, page.items().size());
        assertTrue(page.items().get(0).overdue());
        assertEquals(1, page.overdueTotal());
    }
}
