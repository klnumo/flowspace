package kz.kaznu.diplom.processplatform.collab;

import java.time.Instant;

/**
 * @param generated true for documents created by an automatic step
 * @param deletable whether the caller may remove the file
 */
public record AttachmentResponse(
        String id,
        String name,
        String contentType,
        long size,
        String taskId,
        String taskName,
        String uploadedByName,
        Instant createdAt,
        boolean generated,
        boolean deletable) {
}
