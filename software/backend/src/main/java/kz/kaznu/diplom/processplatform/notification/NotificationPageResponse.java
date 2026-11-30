package kz.kaznu.diplom.processplatform.notification;

import java.util.List;

public record NotificationPageResponse(int unreadCount, List<NotificationResponse> items) {
}
