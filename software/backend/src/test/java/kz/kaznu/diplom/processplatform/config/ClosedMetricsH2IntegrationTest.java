package kz.kaznu.diplom.processplatform.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** No metrics password and anonymous access not allowed: the endpoint is closed to everybody. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:process-platform-closed-metrics-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.security.local-auth-enabled=false",
        "process-platform.security.metrics.password=",
        "process-platform.security.metrics.allow-anonymous=false",
        "process-platform.security.cors.allowed-origins="
})
@AutoConfigureMockMvc
@AutoConfigureObservability
class ClosedMetricsH2IntegrationTest {

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired
    MockMvc mockMvc;

    @Test
    void prometheusIsClosedAndCrossOriginIsNotAllowed() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isForbidden());
        mockMvc.perform(options("/api/v1/tasks")
                        .header("Origin", "https://ui.example.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
