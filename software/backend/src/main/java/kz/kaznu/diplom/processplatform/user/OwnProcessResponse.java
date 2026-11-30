package kz.kaznu.diplom.processplatform.user;

import java.time.Instant;

/** A process instance started by the caller; {@code endedAt} is null while it runs. */
public record OwnProcessResponse(
        String id,
        String processDefinitionKey,
        String processName,
        String businessKey,
        Instant startedAt,
        Instant endedAt) {
}
