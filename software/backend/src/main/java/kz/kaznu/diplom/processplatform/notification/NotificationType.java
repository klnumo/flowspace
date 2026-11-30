package kz.kaznu.diplom.processplatform.notification;

public enum NotificationType {
    /** A task was assigned to the user. */
    TASK_ASSIGNED,
    /** A task appeared that the user or one of their groups may claim. */
    TASK_AVAILABLE,
    /** The deadline of a task has passed. */
    TASK_OVERDUE,
    /** An overdue task was reassigned or opened to another group. */
    TASK_ESCALATED,
    TASK_DELEGATED,
    /** A delegated task was returned to its owner. */
    TASK_RETURNED,
    COMMENT_ADDED,
    /** Message of an automatic "notify" step. */
    PROCESS_MESSAGE,
    /** An automatic step generated a document. */
    DOCUMENT_READY
}
