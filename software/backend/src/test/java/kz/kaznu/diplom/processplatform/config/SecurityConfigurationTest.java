package kz.kaznu.diplom.processplatform.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigurationTest {

    private final SecurityConfiguration configuration = new SecurityConfiguration();

    @Test
    void mapsKeycloakProcessWriteRealmRoleToProtectedApiAuthority() {
        Jwt jwt = jwt(Map.of("realm_access", Map.of("roles", List.of("process:write"))));

        Authentication authentication = configuration.jwtAuthenticationConverter().convert(jwt);

        assertThat(authentication.getAuthorities())
                .extracting("authority")
                .contains("SCOPE_process:write");
    }

    @Test
    void retainsStandardScopesWithoutGrantingWriteRole() {
        Jwt jwt = jwt(Map.of("scope", "openid profile"));

        Authentication authentication = configuration.jwtAuthenticationConverter().convert(jwt);

        assertThat(authentication.getAuthorities())
                .extracting("authority")
                .contains("SCOPE_openid", "SCOPE_profile")
                .doesNotContain("SCOPE_process:write");
    }

    private static Jwt jwt(Map<String, Object> claims) {
        return Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .claim("sub", "test-user")
                .claims(values -> values.putAll(claims))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build();
    }
}
