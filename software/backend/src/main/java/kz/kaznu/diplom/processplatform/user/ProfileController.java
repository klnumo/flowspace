package kz.kaznu.diplom.processplatform.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kz.kaznu.diplom.processplatform.api.InvalidRequestException;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@RestController
@Validated
@RequestMapping("/api/v1")
public class ProfileController {

    /** Absent fields keep their current value. */
    public record PreferencesRequest(
            @Pattern(regexp = "ru|kk|en") String language,
            Boolean emailEnabled,
            @Size(max = 20) List<String> mutedTypes) {
    }

    private static final int MAX_COLLEAGUES = 50;

    private final CurrentUserResolver users;
    private final ProfileService profiles;
    private final PreferenceService preferences;
    private final UserDirectory directory;

    public ProfileController(
            CurrentUserResolver users,
            ProfileService profiles,
            PreferenceService preferences,
            UserDirectory directory) {
        this.users = users;
        this.profiles = profiles;
        this.preferences = preferences;
        this.directory = directory;
    }

    @GetMapping("/me")
    public ProfileResponse me(Authentication authentication) {
        return profiles.profile(users.resolve(authentication));
    }

    @GetMapping("/me/processes")
    public List<OwnProcessResponse> ownProcesses(
            Authentication authentication,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return profiles.ownProcesses(users.resolve(authentication), limit);
    }

    @PutMapping("/me/preferences")
    public Preferences save(Authentication authentication, @Valid @RequestBody PreferencesRequest request) {
        CurrentUser user = users.resolve(authentication);
        Preferences current = preferences.get(user.tenantId(), user.userId());
        List<String> muted = current.mutedTypes();
        if (request.mutedTypes() != null) {
            List<String> known = Arrays.stream(NotificationType.values()).map(Enum::name).toList();
            if (!known.containsAll(request.mutedTypes())) {
                throw new InvalidRequestException("Неизвестный тип уведомления.");
            }
            muted = request.mutedTypes().stream().distinct().toList();
        }
        Preferences updated = new Preferences(
                request.language() == null ? current.language() : request.language(),
                request.emailEnabled() == null ? current.emailEnabled() : request.emailEnabled(),
                muted);
        preferences.save(user.tenantId(), user.userId(), updated);
        return updated;
    }

    /** Colleagues who can take over a task: users of the same organisation who have signed in. */
    @GetMapping("/users")
    @PreAuthorize("hasAuthority('SCOPE_process:write')")
    public List<ColleagueResponse> colleagues(
            Authentication authentication,
            @RequestParam(required = false) @Size(max = 100) String q) {
        CurrentUser user = users.resolve(authentication);
        String text = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        return directory.list(user.tenantId()).stream()
                .filter(other -> other.canWrite() && !other.userId().equals(user.userId()))
                .filter(other -> text.isEmpty()
                        || (other.displayName() + ' ' + other.username()).toLowerCase(Locale.ROOT).contains(text))
                .limit(MAX_COLLEAGUES)
                .map(other -> new ColleagueResponse(
                        other.userId(), other.username(), other.displayName(), other.groups()))
                .toList();
    }
}
