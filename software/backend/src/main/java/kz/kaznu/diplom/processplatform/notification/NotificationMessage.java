package kz.kaznu.diplom.processplatform.notification;

/**
 * Content of a notification.
 *
 * @param subject task, process or document name shown to the user
 * @param message optional free text (comment of a delegation, text of an automatic step)
 */
public record NotificationMessage(
        NotificationType type,
        String subject,
        String message,
        String taskId,
        String processInstanceId) {
}
