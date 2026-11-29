package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessDefinitionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessInstanceResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskPageResponse;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProcessExecutionIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired
    ProcessDefinitionService definitionService;

    @Autowired
    ProcessInstanceService instanceService;

    @Autowired
    ProcessTaskService taskService;

    @Test
    void deploysStartsListsAndCompletesWithinTenantBoundary() throws Exception {
        ClassPathResource bpmnResource = new ClassPathResource("processes/approval-example.bpmn20.xml");
        String bpmnXml;
        try (var inputStream = bpmnResource.getInputStream()) {
            bpmnXml = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
        DeployProcessRequest request = new DeployProcessRequest("approvalExample", "Approval example", bpmnXml);

        ProcessDefinitionResponse deployed = definitionService.deploy("tenant-a", request);

        assertEquals("tenant-a", deployed.tenantId());
        assertEquals("requestDescription", deployed.startFormFields().get(0).id());
        assertEquals(1, definitionService.list("tenant-a").size());
        assertTrue(definitionService.list("tenant-b").isEmpty());

        ProcessInstanceResponse started = instanceService.start(
                "tenant-a",
                "initiator",
                "approvalExample",
                new StartProcessRequest(
                        "case-1",
                        Map.of("requestDescription", "Synthetic integration-test request")));
        assertEquals("RUNNING", started.status());
        assertEquals("tenant-a", started.tenantId());

        TaskPageResponse tasks = taskService.listAssigned("tenant-a", "reviewer", 0, 20);
        assertEquals(1, tasks.items().size());
        assertEquals("reviewComment", tasks.items().get(0).formFields().get(0).id());
        assertTrue(taskService.listAssigned("tenant-b", "reviewer", 0, 20).items().isEmpty());

        taskService.completeAssigned("tenant-a", "reviewer", tasks.items().get(0).id(), Map.of());

        ProcessInstanceResponse completed = instanceService.get("tenant-a", "initiator", started.id());
        assertEquals("COMPLETED", completed.status());
        assertEquals("tenant-a", completed.tenantId());
    }
}
