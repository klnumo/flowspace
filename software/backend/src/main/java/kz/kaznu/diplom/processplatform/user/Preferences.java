package kz.kaznu.diplom.processplatform.user;

import java.util.List;

/**
 * Notification settings of a user.
 *
 * @param language     "ru", "kk" or "en"; used for e-mails
 * @param emailEnabled whether notifications are also sent by e-mail
 * @param mutedTypes   notification types the user does not want to receive at all
 */
public record Preferences(String language, boolean emailEnabled, List<String> mutedTypes) {

    public static final Preferences DEFAULT = new Preferences("ru", true, List.of());
}
