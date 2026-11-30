package kz.kaznu.diplom.processplatform.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.CurrentUserResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    /** @param ids notifications to mark; empty or absent means all of them */
    public record MarkReadRequest(@Size(max = 200) List<Long> ids) {
    }

    private final NotificationService notifications;
    private final CurrentUserResolver users;

    public NotificationController(NotificationService notifications, CurrentUserResolver users) {
        this.notifications = notifications;
        this.users = users;
    }

    @GetMapping
    public NotificationPageResponse list(
            Authentication authentication,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int limit) {
        CurrentUser user = users.resolve(authentication);
        return notifications.list(user.tenantId(), user.userId(), user.groups(), limit);
    }

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Authentication authentication, @Valid @RequestBody MarkReadRequest request) {
        CurrentUser user = users.resolve(authentication);
        notifications.markRead(user.tenantId(), user.userId(), user.groups(), request.ids());
    }
}
