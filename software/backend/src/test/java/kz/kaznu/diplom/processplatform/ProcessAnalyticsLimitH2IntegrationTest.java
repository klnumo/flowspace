package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DailyAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** More history than {@code max-rows}: the report is marked truncated and totals stay exact. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-analytics-limit-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.analytics.max-rows=2",
        "process-platform.analytics.batch-size=1"
})
class ProcessAnalyticsLimitH2IntegrationTest {

    private static final String TENANT = "tenant-limit";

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
    void marksTheReportTruncatedAndKeepsTotalsExact() {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn"
                             targetNamespace="urn:test">
                  <process id="limitFlow" name="Limit" isExecutable="true">
                    <startEvent id="s"/>
                    <userTask id="only" name="Only" flowable:assignee="alice" flowable:dueDate="2999-01-01T00:00:00"/>
                    <endEvent id="e"/>
                    <sequenceFlow id="f1" sourceRef="s" targetRef="only"/>
                    <sequenceFlow id="f2" sourceRef="only" targetRef="e"/>
                  </process>
                </definitions>
                """;
        definitionService.deploy(TENANT, new DeployProcessRequest("limitFlow", "Limit", xml));
        for (int i = 0; i < 4; i++) {
            instanceService.start(TENANT, "alice", "limitFlow", new StartProcessRequest(null, Map.of()));
        }
        taskService.listAssigned(TENANT, "alice", 0, 3).items()
                .forEach(task -> taskService.completeAssigned(TENANT, "alice", task.id(), Map.of()));

        ProcessAnalyticsResponse report = analyticsService.summarize(TENANT, 30, Instant.now().plusSeconds(5));

        assertTrue(report.truncated());
        assertEquals(4, report.instances().startedCount());
        assertEquals(3, report.instances().completedCount());
        assertEquals(1, report.instances().activeCount());
        assertEquals(3, report.overdue().completedTaskCount());
        assertEquals(4, report.overdue().tasksWithDueDateCount());
        // Details come from at most two rows of each query.
        assertEquals(2, report.tasks().get(0).completedCount());
        assertEquals(2, report.daily().stream().mapToLong(DailyAnalyticsResponse::completedTasks).sum());
    }
}
