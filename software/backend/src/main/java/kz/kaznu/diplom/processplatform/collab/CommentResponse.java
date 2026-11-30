package kz.kaznu.diplom.processplatform.collab;

import java.time.Instant;

public record CommentResponse(
        String id,
        String taskId,
        String taskName,
        String authorId,
        String authorName,
        String text,
        Instant createdAt) {
}
