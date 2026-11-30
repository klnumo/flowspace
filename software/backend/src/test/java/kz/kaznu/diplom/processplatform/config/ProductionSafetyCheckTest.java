package kz.kaznu.diplom.processplatform.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSafetyCheckTest {

    @Test
    void acceptsACompleteConfiguration() {
        assertThat(ProductionSafetyCheck.problems(safe())).isEmpty();
    }

    @Test
    void rejectsLocalAuthEmptyIssuerAndWeakSecrets() {
        MockEnvironment environment = safe()
                .withProperty("process-platform.security.local-auth-enabled", "true")
                .withProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri", "")
                .withProperty("spring.datasource.password", "process_platform_dev")
                .withProperty("process-platform.security.metrics.password", "CHANGE_ME_metrics_password");

        assertThat(ProductionSafetyCheck.problems(environment))
                .hasSize(4)
                .anyMatch(problem -> problem.contains("LOCAL_AUTH_ENABLED"))
                .anyMatch(problem -> problem.contains("KEYCLOAK_ISSUER_URI"))
                .anyMatch(problem -> problem.contains("DB_PASSWORD"))
                .anyMatch(problem -> problem.contains("METRICS_PASSWORD"))
                .noneMatch(problem -> problem.contains("process_platform_dev"));
    }

    @Test
    void rejectsPlainHttpIssuerWildcardCorsOpenMetricsAndSchemaDrop() {
        MockEnvironment environment = safe()
                .withProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri", "http://sso/realms/x")
                .withProperty("process-platform.security.cors.allowed-origins", "https://a.example.test,*")
                .withProperty("process-platform.security.metrics.allow-anonymous", "true")
                .withProperty("flowable.database-schema-update", "create-drop");

        assertThat(ProductionSafetyCheck.problems(environment)).hasSize(4);
    }

    @Test
    void failsTheStartUpWithAReadableMessage() {
        var verifier = ProductionSafetyCheck.productionConfigurationVerifier(new MockEnvironment());

        assertThatThrownBy(() -> verifier.postProcessBeanFactory(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Unsafe production configuration");
    }

    @Test
    void wildcardCorsOriginIsRejectedInEveryProfile() {
        assertThat(SecurityConfiguration.allowedOrigins(" ")).isEmpty();
        assertThat(SecurityConfiguration.allowedOrigins("https://a.example.test, https://b.example.test"))
                .containsExactly("https://a.example.test", "https://b.example.test");
        assertThatThrownBy(() -> SecurityConfiguration.allowedOrigins("*"))
                .isInstanceOf(IllegalStateException.class);
    }

    private static MockEnvironment safe() {
        return new MockEnvironment()
                .withProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri",
                        "https://flowspace.example.test/realms/process-platform")
                .withProperty("spring.datasource.password", "a-long-random-database-secret")
                .withProperty("process-platform.security.metrics.password", "a-long-random-metrics-secret")
                .withProperty("process-platform.security.metrics.allow-anonymous", "false")
                .withProperty("flowable.database-schema-update", "false");
    }
}
