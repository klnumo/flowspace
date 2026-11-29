package kz.kaznu.diplom.processplatform.security;

import org.springframework.security.core.Authentication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class TenantIdResolver {

    @Value("${process-platform.security.local-tenant:demo}")
    private String localTenant;

    @Value("${process-platform.security.local-groups:reviewers,managers}")
    private String localGroups = "";

    @Value("${process-platform.security.candidate-groups:reviewers,managers}")
    private String allowedGroups = "reviewers,managers";

    public String requireTenantId(Authentication authentication) {
        if (authentication instanceof UsernamePasswordAuthenticationToken) {
            return localTenant();
        }
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            throw new InvalidTenantClaimException();
        }

        String tenantId = jwtAuthentication.getToken().getClaimAsString("tenant_id");
        if (tenantId == null || tenantId.isBlank()) {
            throw new InvalidTenantClaimException();
        }
        return tenantId;
    }

    public String requireSubject(Authentication authentication) {
        if (authentication instanceof UsernamePasswordAuthenticationToken basicAuthentication) {
            return basicAuthentication.getName();
        }
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            throw new InvalidTenantClaimException();
        }

        String subject = jwtAuthentication.getToken().getSubject();
        if (subject == null || subject.isBlank()) {
            throw new InvalidTenantClaimException();
        }
        return subject;
    }

    /**
     * Groups used for candidate-group task assignment: JWT "groups" claim and realm roles
     * (Keycloak), or the configured local groups for Basic Auth. Only names on the configured
     * whitelist (process-platform.security.candidate-groups) are returned, so technical roles
     * such as process:write never act as groups.
     */
    public List<String> resolveGroups(Authentication authentication) {
        Set<String> groups = new LinkedHashSet<>();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            var claims = jwtAuthentication.getToken().getClaims();
            if (claims.get("groups") instanceof Collection<?> values) {
                values.forEach(value -> addGroup(groups, value));
            }
            if (claims.get("realm_access") instanceof Map<?, ?> realmAccess
                    && realmAccess.get("roles") instanceof Collection<?> roles) {
                roles.forEach(value -> addGroup(groups, value));
            }
        } else if (authentication instanceof UsernamePasswordAuthenticationToken) {
            for (String group : localGroups.split(",")) addGroup(groups, group);
        }
        Set<String> allowed = new java.util.HashSet<>();
        for (String group : allowedGroups.split(",")) {
            if (!group.isBlank()) allowed.add(group.trim());
        }
        groups.retainAll(allowed);
        return List.copyOf(groups);
    }

    private static void addGroup(Set<String> groups, Object value) {
        if (!(value instanceof String text)) return;
        String group = text.startsWith("/") ? text.substring(1) : text;
        if (!group.isBlank() && group.length() <= 255) groups.add(group.trim());
    }

    private String localTenant() {
        if (localTenant.isBlank()) {
            throw new InvalidTenantClaimException();
        }
        return localTenant;
    }
}
