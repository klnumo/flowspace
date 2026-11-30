package kz.kaznu.diplom.processplatform.user;

import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;

/** Reads the caller's identity from the authentication: Keycloak claims or the local Basic Auth account. */
@Component
public class CurrentUserResolver {

    /** Realm role that may change the tariff plan of the organisation. */
    public static final String ADMIN_ROLE = "tenant:admin";
    private static final String WRITE_AUTHORITY = "SCOPE_process:write";

    private final TenantIdResolver tenantIdResolver;
    private final String localEmail;

    public CurrentUserResolver(
            TenantIdResolver tenantIdResolver,
            @Value("${process-platform.mail.local-user-email:student@example.local}") String localEmail) {
        this.tenantIdResolver = tenantIdResolver;
        this.localEmail = localEmail;
    }

    public CurrentUser resolve(Authentication authentication) {
        String tenantId = tenantIdResolver.requireTenantId(authentication);
        String userId = tenantIdResolver.requireSubject(authentication);
        boolean canWrite = authentication.getAuthorities().stream()
                .anyMatch(authority -> WRITE_AUTHORITY.equals(authority.getAuthority()));
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String username = jwt.getToken().getClaimAsString("preferred_username");
            String name = jwt.getToken().getClaimAsString("name");
            Object realmAccess = jwt.getToken().getClaims().get("realm_access");
            boolean admin = realmAccess instanceof Map<?, ?> access
                    && access.get("roles") instanceof Collection<?> roles
                    && roles.contains(ADMIN_ROLE);
            return new CurrentUser(tenantId, userId, username, firstNonBlank(name, username, userId),
                    jwt.getToken().getClaimAsString("email"), tenantIdResolver.resolveGroups(authentication),
                    canWrite, admin);
        }
        // The single local account of the Basic Auth fallback administers its own demo tenant.
        return new CurrentUser(tenantId, userId, userId, userId, localEmail,
                tenantIdResolver.resolveGroups(authentication), canWrite, true);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return "";
    }
}
