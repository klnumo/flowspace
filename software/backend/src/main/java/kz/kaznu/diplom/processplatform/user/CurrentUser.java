package kz.kaznu.diplom.processplatform.user;

import java.util.List;

/** The caller of the current request, as described by the credential. */
public record CurrentUser(
        String tenantId,
        String userId,
        String username,
        String displayName,
        String email,
        List<String> groups,
        boolean canWrite,
        boolean tenantAdmin) {
}
