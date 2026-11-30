package kz.kaznu.diplom.processplatform.user;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

@Service
public class PreferenceService {

    private final JdbcTemplate jdbc;

    public PreferenceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Preferences get(String tenantId, String userId) {
        return jdbc.query("""
                        SELECT language, email_enabled, muted_types FROM app_user_preference
                        WHERE tenant_id = ? AND user_id = ?
                        """,
                (row, index) -> {
                    String muted = row.getString("muted_types");
                    return new Preferences(row.getString("language"), row.getBoolean("email_enabled"),
                            muted.isBlank() ? List.of() : Arrays.asList(muted.split(",")));
                },
                tenantId, userId).stream().findFirst().orElse(Preferences.DEFAULT);
    }

    @Transactional
    public void save(String tenantId, String userId, Preferences preferences) {
        String muted = String.join(",", preferences.mutedTypes());
        int updated = jdbc.update("""
                        UPDATE app_user_preference SET language = ?, email_enabled = ?, muted_types = ?
                        WHERE tenant_id = ? AND user_id = ?
                        """,
                preferences.language(), preferences.emailEnabled(), muted, tenantId, userId);
        if (updated == 0) {
            jdbc.update("""
                            INSERT INTO app_user_preference (tenant_id, user_id, language, email_enabled, muted_types)
                            VALUES (?, ?, ?, ?, ?)
                            """,
                    tenantId, userId, preferences.language(), preferences.emailEnabled(), muted);
        }
    }
}
