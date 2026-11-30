package kz.kaznu.diplom.processplatform.notification;

import java.time.Instant;

public record NotificationResponse(
        long id,
        String type,
        String subject,
        String message,
        String taskId,
        String processInstanceId,
        Instant createdAt,
        boolean read) {
}
