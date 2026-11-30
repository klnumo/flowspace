package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskPageResponse;
import kz.kaznu.diplom.processplatform.api.dto.TaskResponse;
import kz.kaznu.diplom.processplatform.service.ProcessAnalyticsService;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Server-side task search, analytics bounds and migrations; run against H2 and PostgreSQL. */
abstract class AbstractTaskSearchScenario {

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

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void searchesAllVisibleTasksWithoutWideningAccess() {
        deploy("search-a", "approveFlow", "Согласовать заявку");
        deploy("search-a", "percentFlow", "Скидка 100% по_акции");
        deploy("search-b", "approveFlow", "Согласовать заявку");
        String first = start("search-a", "approveFlow");
        start("search-a", "approveFlow");
        start("search-a", "percentFlow");
        String foreign = start("search-b", "approveFlow");

        assertEquals(3, search("search-a", "alice", null).size());
        assertEquals(3, search("search-a", "alice", "  ").size());
        assertEquals(2, search("search-a", "alice", "СОГЛАСОВАТЬ").size());
        assertEquals(1, search("search-a", "alice", "100%").size());
        assertEquals(1, search("search-a", "alice", "%").size());
        assertEquals(1, search("search-a", "alice", "_").size());
        assertTrue(search("search-a", "alice", "нет такой задачи").isEmpty());

        List<TaskResponse> byInstance = search("search-a", "alice", first);
        assertEquals(1, byInstance.size());
        assertEquals(first, byInstance.get(0).processInstanceId());
        assertEquals(1, search("search-a", "alice", byInstance.get(0).id()).size());

        assertTrue(search("search-a", "mallory", "Согласовать").isEmpty());
        assertTrue(search("search-a", "mallory", first).isEmpty());
        assertTrue(search("search-a", "alice", foreign).isEmpty());

        TaskPageResponse page = taskService.listAssigned("search-a", "alice", List.of(), "согласовать", 0, 1);
        assertTrue(page.hasNext());
        assertFalse(taskService.listAssigned("search-a", "alice", List.of(), "согласовать", 1, 1).hasNext());
    }

    @Test
    void completedTaskQueriesStayWithinTheTenant() {
        deploy("window-a", "approveFlow", "Согласовать заявку");
        deploy("window-b", "approveFlow", "Согласовать заявку");
        start("window-a", "approveFlow");
        start("window-b", "approveFlow");
        for (String tenant : List.of("window-a", "window-b")) {
            String taskId = search(tenant, "alice", null).get(0).id();
            taskService.completeAssigned(tenant, "alice", taskId, Map.of());
        }

        ProcessAnalyticsResponse report = analyticsService.summarize("window-a", 30, Instant.now().plusSeconds(5));
        assertEquals(1, report.overdue().completedTaskCount());
        assertEquals(0, report.overdue().tasksWithDueDateCount());
        assertEquals(1, report.tasks().get(0).completedCount());
        assertFalse(report.truncated());

        // The period ends before the task was completed.
        ProcessAnalyticsResponse past = analyticsService.summarize(
                "window-a", 30, Instant.now().minusSeconds(3600));
        assertEquals(0, past.overdue().completedTaskCount());
    }

    @Test
    void flywayCreatesTheAuditTable() {
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" = '1' AND \"success\" = TRUE",
                Integer.class));
        assertTrue(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_audit_log", Integer.class) >= 0);
    }

    private List<TaskResponse> search(String tenantId, String user, String query) {
        return taskService.listAssigned(tenantId, user, List.of(), query, 0, 50).items();
    }

    private void deploy(String tenantId, String key, String taskName) {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn"
                             targetNamespace="urn:test">
                  <process id="%s" name="%s" isExecutable="true">
                    <startEvent id="s"/>
                    <userTask id="only" name="%s" flowable:assignee="alice"/>
                    <endEvent id="e"/>
                    <sequenceFlow id="f1" sourceRef="s" targetRef="only"/>
                    <sequenceFlow id="f2" sourceRef="only" targetRef="e"/>
                  </process>
                </definitions>
                """.formatted(key, key, taskName);
        definitionService.deploy(tenantId, new DeployProcessRequest(key, key, xml));
    }

    private String start(String tenantId, String key) {
        return instanceService.start(tenantId, "alice", key, new StartProcessRequest(null, Map.of())).id();
    }
}
