package kz.kaznu.diplom.processplatform.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Local auth is on here to prove that an API user cannot read metrics and the metrics user cannot use the API. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-platform-actuator-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.security.local-auth-enabled=true",
        "process-platform.security.local-username=api-user",
        "process-platform.security.local-password=api-password-for-test",
        "process-platform.security.metrics.password=metrics-password-for-test",
        "process-platform.security.metrics.allow-anonymous=false",
        "process-platform.security.cors.allowed-origins=https://ui.example.test"
})
@AutoConfigureMockMvc
@AutoConfigureObservability
class ActuatorAndCorsSecurityH2IntegrationTest {

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired
    MockMvc mockMvc;

    @Test
    void healthAndProbesArePublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void prometheusRequiresTheMetricsAccount() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("metrics", "wrong")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("api-user", "api-password-for-test")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("metrics", "metrics-password-for-test")))
                .andExpect(status().isOk());
    }

    @Test
    void metricsAccountHasNoApiAccess() throws Exception {
        mockMvc.perform(get("/api/v1/process-definitions").with(httpBasic("metrics", "metrics-password-for-test")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/process-definitions").with(httpBasic("api-user", "api-password-for-test")))
                .andExpect(status().isOk());
    }

    @Test
    void corsAllowsOnlyListedOrigins() throws Exception {
        mockMvc.perform(options("/api/v1/tasks")
                        .header("Origin", "https://ui.example.test")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://ui.example.test"));
        mockMvc.perform(options("/api/v1/tasks")
                        .header("Origin", "https://evil.example.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
