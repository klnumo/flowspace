package kz.kaznu.diplom.processplatform.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Stops a production start-up with a readable message when the configuration is unsafe. It runs before any
 * other bean is created. Configured values are never printed.
 */
@Configuration
@Profile("prod")
public class ProductionSafetyCheck {

    private static final int MIN_SECRET_LENGTH = 12;
    private static final Set<String> KNOWN_DEFAULTS = Set.of(
            "process_platform_dev", "local-only-password", "student123", "viewer123", "admin123");

    @Bean
    static BeanFactoryPostProcessor productionConfigurationVerifier(Environment environment) {
        return beanFactory -> {
            List<String> problems = problems(environment);
            if (!problems.isEmpty()) {
                throw new IllegalStateException(
                        "Unsafe production configuration:\n - " + String.join("\n - ", problems));
            }
        };
    }

    static List<String> problems(Environment environment) {
        List<String> problems = new ArrayList<>();
        if (flag(environment, "process-platform.security.local-auth-enabled")) {
            problems.add("LOCAL_AUTH_ENABLED must be false: Basic Auth is for local development only.");
        }
        String issuer = value(environment, "spring.security.oauth2.resourceserver.jwt.issuer-uri");
        if (issuer.isEmpty()) {
            problems.add("KEYCLOAK_ISSUER_URI is empty: tokens could not be verified against the issuer.");
        } else if (!issuer.toLowerCase(Locale.ROOT).startsWith("https://")) {
            problems.add("KEYCLOAK_ISSUER_URI must be an https:// URL.");
        }
        checkSecret(problems, "DB_PASSWORD", value(environment, "spring.datasource.password"));
        checkSecret(problems, "METRICS_PASSWORD", value(environment, "process-platform.security.metrics.password"));
        if (flag(environment, "process-platform.security.metrics.allow-anonymous")) {
            problems.add("METRICS_ALLOW_ANONYMOUS must be false.");
        }
        for (String origin : value(environment, "process-platform.security.cors.allowed-origins").split(",")) {
            String trimmed = origin.trim();
            if (!trimmed.isEmpty() && !trimmed.toLowerCase(Locale.ROOT).startsWith("https://")) {
                problems.add("CORS_ALLOWED_ORIGINS may contain only explicit https:// origins.");
                break;
            }
        }
        if (value(environment, "flowable.database-schema-update").toLowerCase(Locale.ROOT).contains("drop")) {
            problems.add("FLOWABLE_SCHEMA_UPDATE must not drop the schema.");
        }
        return problems;
    }

    private static void checkSecret(List<String> problems, String name, String secret) {
        if (secret.length() < MIN_SECRET_LENGTH) {
            problems.add(name + " must be set and at least " + MIN_SECRET_LENGTH + " characters long.");
        } else if (KNOWN_DEFAULTS.contains(secret) || secret.toUpperCase(Locale.ROOT).contains("CHANGE_ME")) {
            problems.add(name + " still has a development or placeholder value.");
        }
    }

    private static boolean flag(Environment environment, String key) {
        return Boolean.parseBoolean(value(environment, key));
    }

    private static String value(Environment environment, String key) {
        return environment.getProperty(key, "").trim();
    }
}
