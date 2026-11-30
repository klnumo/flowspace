package kz.kaznu.diplom.processplatform.user;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Users of each tenant, collected from their API calls. The platform has no access to the identity
 * provider's user list, so a colleague becomes selectable (delegation, group e-mails) after the first sign-in.
 */
@Component
public class UserDirectory {

    private static final Duration REFRESH_AFTER = Duration.ofMinutes(1);
    private static final String COLUMNS =
            "tenant_id, user_id, username, display_name, email, groups_csv, can_write, first_seen";
    private static final RowMapper<DirectoryUser> MAPPER = (row, index) -> new DirectoryUser(
            row.getString("tenant_id"),
            row.getString("user_id"),
            row.getString("username"),
            row.getString("display_name"),
            row.getString("email"),
            splitGroups(row.getString("groups_csv")),
            row.getBoolean("can_write"),
            row.getObject("first_seen", OffsetDateTime.class).toInstant());

    private record Seen(CurrentUser user, Instant at) {
    }

    private final JdbcTemplate jdbc;
    private final Map<String, Seen> recent = new ConcurrentHashMap<>();

    public UserDirectory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Creates or refreshes the entry of the caller; repeated calls within a minute do not touch the database. */
    public void record(CurrentUser user) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String key = user.tenantId() + '\n' + user.userId();
        Seen seen = recent.get(key);
        if (seen != null && seen.user().equals(user) && seen.at().plus(REFRESH_AFTER).isAfter(now)) return;
        if (update(user, now) == 0) {
            try {
                jdbc.update("INSERT INTO app_user (" + COLUMNS + ", last_seen) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        user.tenantId(), user.userId(), limit(user.username(), 255), limit(user.displayName(), 255),
                        limit(user.email(), 320), joinGroups(user.groups()), user.canWrite(), utc(now), utc(now));
            } catch (DuplicateKeyException concurrentInsert) {
                update(user, now);
            }
        }
        recent.put(key, new Seen(user, now));
    }

    private int update(CurrentUser user, Instant now) {
        return jdbc.update("""
                        UPDATE app_user SET username = ?, display_name = ?, email = ?, groups_csv = ?,
                            can_write = ?, last_seen = ?
                        WHERE tenant_id = ? AND user_id = ?
                        """,
                limit(user.username(), 255), limit(user.displayName(), 255), limit(user.email(), 320),
                joinGroups(user.groups()), user.canWrite(), utc(now), user.tenantId(), user.userId());
    }

    public Optional<DirectoryUser> find(String tenantId, String userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_user WHERE tenant_id = ? AND user_id = ?",
                MAPPER, tenantId, userId).stream().findFirst();
    }

    /** Human readable name, or the identifier itself when the user is unknown. */
    public String displayName(String tenantId, String userId) {
        if (userId == null) return null;
        return find(tenantId, userId).map(DirectoryUser::displayName)
                .filter(name -> !name.isBlank())
                .orElse(userId);
    }

    /** All users of the tenant, ordered by name. */
    public List<DirectoryUser> list(String tenantId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_user WHERE tenant_id = ? ORDER BY display_name, user_id",
                MAPPER, tenantId);
    }

    public List<DirectoryUser> membersOfGroup(String tenantId, String group) {
        return list(tenantId).stream().filter(user -> user.groups().contains(group)).toList();
    }

    /** Number of users who may change data; viewers do not occupy a seat of the tariff plan. */
    public int countWriters(String tenantId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_user WHERE tenant_id = ? AND can_write = TRUE", Integer.class, tenantId);
        return count == null ? 0 : count;
    }

    /** How many writers of the tenant appeared before this one: seats are given out in this order. */
    public int writersAhead(String tenantId, String userId) {
        Integer count = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM app_user other, app_user me
                        WHERE me.tenant_id = ? AND me.user_id = ? AND other.tenant_id = me.tenant_id
                          AND other.can_write = TRUE
                          AND (other.first_seen < me.first_seen
                               OR (other.first_seen = me.first_seen AND other.user_id < me.user_id))
                        """, Integer.class, tenantId, userId);
        return count == null ? 0 : count;
    }

    private static String joinGroups(List<String> groups) {
        return limit(String.join(",", groups), 2000);
    }

    private static List<String> splitGroups(String csv) {
        return csv == null || csv.isBlank() ? List.of() : Arrays.asList(csv.split(","));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static String limit(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
