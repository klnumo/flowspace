package kz.kaznu.diplom.processplatform.api.dto;

import java.time.Instant;

public record ProcessVersionResponse(
        String id,
        String key,
        String name,
        int version,
        Instant deployedAt) {
}
