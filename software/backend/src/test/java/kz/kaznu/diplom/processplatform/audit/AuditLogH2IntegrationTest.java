package kz.kaznu.diplom.processplatform.audit;

import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-platform-audit-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.security.local-auth-enabled=false"
})
@AutoConfigureMockMvc
class AuditLogH2IntegrationTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="urn:test">
              <process id="auditFlow" name="Audit" isExecutable="true">
                <startEvent id="s"/>
                <userTask id="review" name="Task" flowable:candidateGroups="reviewers"/>
                <endEvent id="e"/>
                <sequenceFlow id="f1" sourceRef="s" targetRef="review"/>
                <sequenceFlow id="f2" sourceRef="review" targetRef="e"/>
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
    AuditService auditService;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    MockMvc mockMvc;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void recordsActionsWithoutFormValuesAndKeepsTenantsApart() {
        deploy("audit-a");
        deploy("audit-a");
        var instance = instanceService.start("audit-a", "alice", "auditFlow",
                new StartProcessRequest("secret-key", Map.of("note", "secret-start")));
        String taskId = taskService.listAssigned("audit-a", "bob", List.of("reviewers"), 0, 20).items().get(0).id();
        taskService.claim("audit-a", "bob", List.of("reviewers"), taskId);
        taskService.unclaim("audit-a", "bob", taskId);
        taskService.claim("audit-a", "bob", List.of("reviewers"), taskId);
        assertThrows(ResourceNotFoundException.class,
                () -> taskService.completeAssigned("audit-a", "eve", taskId, Map.of()));
        taskService.completeAssigned("audit-a", "bob", taskId, Map.of("comment", "secret-complete"));

        var entries = auditService.list("audit-a", null, 0, 50).items();
        assertEquals(
                List.of("TASK_COMPLETED", "TASK_CLAIMED", "TASK_UNCLAIMED", "TASK_CLAIMED",
                        "INSTANCE_STARTED", "PROCESS_UPDATED", "PROCESS_PUBLISHED"),
                entries.stream().map(AuditEntryResponse::action).toList());
        assertEquals("bob", entries.get(0).actor());
        assertEquals(taskId, entries.get(0).targetId());
        assertEquals(instance.id(), entries.get(4).targetId());
        assertEquals("alice", entries.get(4).actor());
        assertEquals("system", entries.get(6).actor());
        assertTrue(entries.stream().noneMatch(entry -> entry.toString().contains("secret")));
        assertTrue(auditService.list("audit-b", null, 0, 50).items().isEmpty());

        var firstPage = auditService.list("audit-a", "TASK_CLAIMED", 0, 1);
        assertEquals(1, firstPage.items().size());
        assertTrue(firstPage.hasNext());
        assertEquals(false, auditService.list("audit-a", "TASK_CLAIMED", 1, 1).hasNext());
    }

    @Test
    void takesActorAndDisplayNameFromJwt() {
        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject("user-uuid")
                .claim("preferred_username", "aigerim")
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token));
        deploy("audit-jwt");

        var entry = auditService.list("audit-jwt", null, 0, 10).items().get(0);
        assertEquals("user-uuid", entry.actor());
        assertEquals("aigerim", entry.actorName());

        auditService.record("audit-jwt", "someone-else", "TEST_ACTION", "TASK", "1", null);
        assertNull(auditService.list("audit-jwt", "TEST_ACTION", 0, 10).items().get(0).actorName());
    }

    @Test
    void rollsBackEntryTogetherWithTheAction() {
        deploy("audit-r");
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            instanceService.start("audit-r", "alice", "auditFlow", new StartProcessRequest(null, Map.of()));
            transaction.setRollbackOnly();
        });
        assertTrue(auditService.list("audit-r", "INSTANCE_STARTED", 0, 10).items().isEmpty());
    }

    @Test
    void apiRequiresWriteAuthorityAndIsTenantScoped() throws Exception {
        auditService.record("audit-api", "alice", "TEST_ACTION", "TASK", "1", null);
        var writer = new SimpleGrantedAuthority("SCOPE_process:write");

        mockMvc.perform(get("/api/v1/audit")
                        .with(jwt().jwt(token -> token.claim("tenant_id", "audit-api"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/audit")
                        .with(jwt().jwt(token -> token.claim("tenant_id", "audit-api")).authorities(writer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].actor").value("alice"));
        mockMvc.perform(get("/api/v1/audit")
                        .with(jwt().jwt(token -> token.claim("tenant_id", "audit-other")).authorities(writer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mockMvc.perform(get("/api/v1/audit?size=101")
                        .with(jwt().jwt(token -> token.claim("tenant_id", "audit-api")).authorities(writer)))
                .andExpect(status().isBadRequest());
    }

    private void deploy(String tenantId) {
        definitionService.deploy(tenantId, new DeployProcessRequest("auditFlow", "Audit", BPMN));
    }
}
