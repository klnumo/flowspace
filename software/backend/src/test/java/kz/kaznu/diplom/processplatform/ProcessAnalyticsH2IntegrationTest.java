package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DailyAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskAnalyticsResponse;
import kz.kaznu.diplom.processplatform.service.ProcessAnalyticsService;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.Map;
import java.util.function.ToLongFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-analytics-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // A batch smaller than the data: the report must be assembled from several pages.
        "process-platform.analytics.batch-size=2"
})
class ProcessAnalyticsH2IntegrationTest {

    private static final String TENANT = "tenant-analytics";
    private static final String OTHER_TENANT = "tenant-analytics-other";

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
    void summarizesInstancesOverdueTasksAndDailyDynamicsPerTenant() {
        // Первый шаг всегда просрочен (срок в прошлом), второй — всегда в срок.
        String twoSteps = """
                <userTask id="first" name="First" flowable:assignee="alice" flowable:dueDate="2020-01-01T00:00:00"/>
                <userTask id="second" name="Second" flowable:assignee="alice" flowable:dueDate="2999-01-01T00:00:00"/>
                <sequenceFlow id="f1" sourceRef="s" targetRef="first"/>
                <sequenceFlow id="f2" sourceRef="first" targetRef="second"/>
                <sequenceFlow id="f3" sourceRef="second" targetRef="e"/>
                """;
        deploy(TENANT, "lateFlow", twoSteps);
        deploy(OTHER_TENANT, "lateFlow", twoSteps);
        deploy(TENANT, "stuckFlow", singleStep("flowable:dueDate=\"2020-01-01T00:00:00\""));
        deploy(TENANT, "noSlaFlow", singleStep(""));

        String finished = start(TENANT, "lateFlow");
        String halfway = start(TENANT, "lateFlow");
        start(TENANT, "lateFlow");
        start(TENANT, "stuckFlow");
        start(TENANT, "noSlaFlow");
        String foreign = start(OTHER_TENANT, "lateFlow");

        complete(TENANT, finished, "First");
        complete(TENANT, finished, "Second");
        complete(TENANT, halfway, "First");
        complete(OTHER_TENANT, foreign, "First");

        ProcessAnalyticsResponse report = analyticsService.summarize(TENANT, 30, Instant.now().plusSeconds(5));

        assertFalse(report.truncated());
        assertEquals(5, report.instances().startedCount());
        assertEquals(1, report.instances().completedCount());
        assertEquals(4, report.instances().activeCount());
        assertTrue(report.instances().averageDurationSeconds() >= 0);

        assertEquals(3, report.overdue().completedTaskCount());
        assertEquals(4, report.overdue().openTaskCount());
        assertEquals(6, report.overdue().tasksWithDueDateCount());
        assertEquals(2, report.overdue().completedLateCount());
        assertEquals(2, report.overdue().openOverdueCount());
        assertEquals(4, report.overdue().overdueCount());
        assertEquals(0.6667, report.overdue().overdueShare(), 0.00001);

        assertEquals(3, report.tasks().size());
        TaskAnalyticsResponse first = step(report, "lateFlow", "first");
        assertEquals(2, first.completedCount());
        assertEquals(3, first.overdueCount());
        TaskAnalyticsResponse second = step(report, "lateFlow", "second");
        assertEquals(1, second.completedCount());
        assertEquals(0, second.overdueCount());
        TaskAnalyticsResponse stuck = step(report, "stuckFlow", "only");
        assertEquals(0, stuck.completedCount());
        assertEquals(1, stuck.overdueCount());
        assertEquals(0, stuck.medianDurationSeconds());

        assertEquals(31, report.daily().size());
        assertEquals(5, sum(report, DailyAnalyticsResponse::startedInstances));
        assertEquals(1, sum(report, DailyAnalyticsResponse::completedInstances));
        assertEquals(3, sum(report, DailyAnalyticsResponse::completedTasks));
        assertEquals(2, sum(report, DailyAnalyticsResponse::lateTasks));

        ProcessAnalyticsResponse other = analyticsService.summarize(OTHER_TENANT, 30, Instant.now().plusSeconds(5));
        assertEquals(1, other.instances().startedCount());
        assertEquals(0, other.instances().completedCount());
        assertEquals(1, other.overdue().overdueCount());

        ProcessAnalyticsResponse empty = analyticsService.summarize("tenant-nobody", 7, Instant.now());
        assertTrue(empty.tasks().isEmpty());
        assertEquals(0, empty.instances().startedCount());
        assertEquals(0, empty.instances().activeCount());
        assertEquals(0, empty.overdue().overdueCount());
        assertEquals(0, empty.overdue().overdueShare());
        assertEquals(8, empty.daily().size());
    }

    private static String singleStep(String taskAttributes) {
        return """
                <userTask id="only" name="Only" flowable:assignee="alice" %s/>
                <sequenceFlow id="f1" sourceRef="s" targetRef="only"/>
                <sequenceFlow id="f2" sourceRef="only" targetRef="e"/>
                """.formatted(taskAttributes);
    }

    private void deploy(String tenantId, String key, String body) {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn"
                             targetNamespace="urn:test">
                  <process id="%s" name="%s" isExecutable="true">
                    <startEvent id="s"/>
                    %s
                    <endEvent id="e"/>
                  </process>
                </definitions>
                """.formatted(key, key, body);
        definitionService.deploy(tenantId, new DeployProcessRequest(key, key, xml));
    }

    private String start(String tenantId, String key) {
        return instanceService.start(tenantId, "alice", key, new StartProcessRequest(null, Map.of())).id();
    }

    private void complete(String tenantId, String instanceId, String taskName) {
        var task = taskService.listAssigned(tenantId, "alice", 0, 50).items().stream()
                .filter(item -> item.processInstanceId().equals(instanceId) && item.name().equals(taskName))
                .findFirst()
                .orElseThrow();
        taskService.completeAssigned(tenantId, "alice", task.id(), Map.of());
    }

    private static TaskAnalyticsResponse step(ProcessAnalyticsResponse report, String processKey, String taskKey) {
        return report.tasks().stream()
                .filter(task -> task.processDefinitionKey().equals(processKey)
                        && task.taskDefinitionKey().equals(taskKey))
                .findFirst()
                .orElseThrow();
    }

    private static long sum(ProcessAnalyticsResponse report, ToLongFunction<DailyAnalyticsResponse> field) {
        return report.daily().stream().mapToLong(field).sum();
    }
}
