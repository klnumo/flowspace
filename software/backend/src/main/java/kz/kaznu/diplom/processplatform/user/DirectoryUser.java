package kz.kaznu.diplom.processplatform.user;

import java.time.Instant;
import java.util.List;

/** A user the backend has seen at least once. */
public record DirectoryUser(
        String tenantId,
        String userId,
        String username,
        String displayName,
        String email,
        List<String> groups,
        boolean canWrite,
        Instant firstSeen) {
}
