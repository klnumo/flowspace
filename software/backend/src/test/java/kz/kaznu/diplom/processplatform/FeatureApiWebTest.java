package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP level: security rules, the user directory interceptor, status codes and downloads. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:feature-api-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.escalation.enabled=false"
})
@AutoConfigureMockMvc
class FeatureApiWebTest {

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired MockMvc mvc;
    @Autowired ProcessDefinitionService definitions;
    @Autowired ProcessInstanceService instances;
    @Autowired TaskService tasks;

    private static RequestPostProcessor as(String subject, String tenant, boolean write, String... roles) {
        return jwt()
                .jwt(token -> token.subject(subject).claim("tenant_id", tenant)
                        .claim("preferred_username", subject).claim("name", "User " + subject)
                        .claim("email", subject + "@example.local")
                        .claim("realm_access", Map.of("roles", List.of(roles))))
                .authorities(write ? List.of(new SimpleGrantedAuthority("SCOPE_process:write")) : List.of());
    }

    @Test
    void profileDirectoryAndPreferences() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/me").with(as("bob", "web", true, "deans", "process:write")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("User bob"))
                .andExpect(jsonPath("$.groups[0]").value("deans"))
                .andExpect(jsonPath("$.tenantAdmin").value(false))
                .andExpect(jsonPath("$.stats.openTasks").value(0));
        mvc.perform(get("/api/v1/users").with(as("alice", "web", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value("bob"))
                .andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get("/api/v1/users").with(as("view", "web", false))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me/processes").with(as("view", "web", false))).andExpect(status().isOk());
        mvc.perform(put("/api/v1/me/preferences").with(as("view", "web", false))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"language\":\"kk\",\"mutedTypes\":[\"COMMENT_ADDED\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("kk"))
                .andExpect(jsonPath("$.emailEnabled").value(true));
        mvc.perform(put("/api/v1/me/preferences").with(as("view", "web", false))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"language\":\"de\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/me/preferences").with(as("view", "web", false))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mutedTypes\":[\"NOPE\"]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/notifications").with(as("view", "web", false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0));
        mvc.perform(post("/api/v1/notifications/read").with(as("view", "web", false))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void planChangeNeedsTheAdminRoleAndSeatsLimitWrites() throws Exception {
        String plan = "{\"plan\":\"PRO\"}";
        mvc.perform(put("/api/v1/billing/plan").with(as("member", "bill", true))
                        .contentType(MediaType.APPLICATION_JSON).content(plan))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(containsString("администратор")));
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/v1/billing").with(as("w" + i, "bill", true))).andExpect(status().isOk());
        }
        // The sixth writer has no seat on the free plan: reading works, changing does not.
        mvc.perform(get("/api/v1/billing").with(as("late", "bill", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.hasSeat").value(false));
        mvc.perform(post("/api/v1/tasks/unknown/claim").with(as("late", "bill", true)))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.detail").value(containsString("Free")));
        mvc.perform(put("/api/v1/billing/plan").with(as("late", "bill", true, "tenant:admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(plan))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("PRO"))
                .andExpect(jsonPath("$.hasSeat").value(true));
        mvc.perform(post("/api/v1/tasks/unknown/claim").with(as("late", "bill", true)))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/billing/plan").with(as("late", "bill", true, "tenant:admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"plan\":\"GOLD\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadsAndDownloadsAttachments() throws Exception {
        String bpmn = """
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:flowable="http://flowable.org/bpmn" targetNamespace="urn:test">
                  <process id="up" isExecutable="true"><startEvent id="s"/>
                    <userTask id="t" flowable:assignee="alice"/><endEvent id="e"/>
                    <sequenceFlow id="f1" sourceRef="s" targetRef="t"/>
                    <sequenceFlow id="f2" sourceRef="t" targetRef="e"/>
                  </process>
                </definitions>
                """;
        definitions.deploy("up", new DeployProcessRequest("up", "up", bpmn));
        instances.start("up", "alice", "up", new StartProcessRequest(null, Map.of()));
        String taskId = tasks.createTaskQuery().taskTenantId("up").singleResult().getId();
        MockMultipartFile file = new MockMultipartFile("file", "Справка 1.pdf", "text/html", new byte[]{1, 2, 3});

        mvc.perform(multipart("/api/v1/tasks/{id}/attachments", taskId).file(file).with(as("alice", "up", false)))
                .andExpect(status().isForbidden());
        String body = mvc.perform(multipart("/api/v1/tasks/{id}/attachments", taskId).file(file)
                        .with(as("alice", "up", true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("application/pdf"))
                .andReturn().getResponse().getContentAsString();
        String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("id").asText();
        mvc.perform(get("/api/v1/attachments/{id}/content", id).with(as("alice", "up", true)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mvc.perform(get("/api/v1/attachments/{id}/content", id).with(as("alice", "other", true)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/tasks/{id}/comments", taskId).with(as("alice", "up", true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/tasks/{id}/comments", taskId).with(as("alice", "up", true))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"ok\"}"))
                .andExpect(status().isCreated());
        mvc.perform(delete("/api/v1/attachments/{id}", id).with(as("alice", "up", false)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/attachments/{id}", id).with(as("alice", "up", true)))
                .andExpect(status().isNoContent());
    }
}
