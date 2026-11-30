package kz.kaznu.diplom.processplatform.notification;

import kz.kaznu.diplom.processplatform.user.DirectoryUser;
import kz.kaznu.diplom.processplatform.user.PreferenceService;
import kz.kaznu.diplom.processplatform.user.Preferences;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-app notifications (stored in the database) with an optional e-mail copy. A notification is addressed to a
 * user or to a candidate group. E-mails leave only after the surrounding transaction commits.
 */
@Service
public class NotificationService {

    /** Older entries are not shown any more. */
    private static final int HISTORY_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final UserDirectory directory;
    private final PreferenceService preferences;
    private final EmailNotifier email;

    public NotificationService(
            JdbcTemplate jdbc,
            UserDirectory directory,
            PreferenceService preferences,
            EmailNotifier email) {
        this.jdbc = jdbc;
        this.directory = directory;
        this.preferences = preferences;
        this.email = email;
    }

    @Transactional
    public void notifyUser(String tenantId, String userId, NotificationMessage message) {
        if (userId == null || userId.isBlank()) return;
        Preferences settings = preferences.get(tenantId, userId);
        if (settings.mutedTypes().contains(message.type().name())) return;
        insert(tenantId, userId, null, message);
        if (email.isEnabled() && settings.emailEnabled()) {
            directory.find(tenantId, userId).ifPresent(user -> sendAfterCommit(Map.of(user, settings), message));
        }
    }

    /**
     * Notifies everybody who belongs to a candidate group.
     *
     * @param exceptUserId a member who should not receive an e-mail (usually the author); may be null
     */
    @Transactional
    public void notifyGroup(String tenantId, String group, NotificationMessage message, String exceptUserId) {
        if (group == null || group.isBlank()) return;
        insert(tenantId, null, group, message);
        if (!email.isEnabled()) return;
        Map<DirectoryUser, Preferences> recipients = new LinkedHashMap<>();
        for (DirectoryUser user : directory.membersOfGroup(tenantId, group)) {
            if (!user.canWrite() || user.userId().equals(exceptUserId)) continue;
            Preferences settings = preferences.get(tenantId, user.userId());
            if (settings.emailEnabled() && !settings.mutedTypes().contains(message.type().name())) {
                recipients.put(user, settings);
            }
        }
        sendAfterCommit(recipients, message);
    }

    private void insert(String tenantId, String userId, String group, NotificationMessage message) {
        jdbc.update("""
                        INSERT INTO app_notification (tenant_id, recipient_user, recipient_group, type, subject,
                            message, task_id, process_instance_id, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                tenantId, userId, group, message.type().name(), limit(message.subject(), 500),
                limit(message.message(), 2000), message.taskId(), message.processInstanceId(),
                OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
    }

    private void sendAfterCommit(Map<DirectoryUser, Preferences> recipients, NotificationMessage message) {
        if (recipients.isEmpty()) return;
        Runnable send = () -> recipients.forEach((user, settings) ->
                email.send(user.email(), settings.language(), message));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /** The newest notifications of the user and of the user's groups. */
    @Transactional(readOnly = true)
    public NotificationPageResponse list(String tenantId, String userId, List<String> groups, int limit) {
        Filter filter = visibleTo(tenantId, userId, groups);
        List<Object> arguments = new ArrayList<>();
        arguments.add(userId);
        arguments.addAll(filter.arguments());
        arguments.add(limit);
        List<NotificationResponse> items = jdbc.query("""
                        SELECT n.id, n.type, n.subject, n.message, n.task_id, n.process_instance_id, n.created_at,
                               r.user_id AS read_by
                        FROM app_notification n
                        LEFT JOIN app_notification_read r ON r.notification_id = n.id AND r.user_id = ?
                        WHERE """ + " " + filter.where() + " ORDER BY n.id DESC LIMIT ?",
                (row, index) -> new NotificationResponse(
                        row.getLong("id"),
                        row.getString("type"),
                        row.getString("subject"),
                        row.getString("message"),
                        row.getString("task_id"),
                        row.getString("process_instance_id"),
                        row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getString("read_by") != null),
                arguments.toArray());
        List<Object> unreadArguments = new ArrayList<>(filter.arguments());
        unreadArguments.add(userId);
        Integer unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_notification n WHERE " + filter.where() + """
                         AND NOT EXISTS (SELECT 1 FROM app_notification_read r
                                         WHERE r.notification_id = n.id AND r.user_id = ?)
                        """,
                Integer.class, unreadArguments.toArray());
        return new NotificationPageResponse(unread == null ? 0 : unread, items);
    }

    /** Marks the listed notifications as read, or all visible ones when {@code ids} is null or empty. */
    @Transactional
    public void markRead(String tenantId, String userId, List<String> groups, List<Long> ids) {
        Filter filter = visibleTo(tenantId, userId, groups);
        List<Object> arguments = new ArrayList<>();
        arguments.add(userId);
        arguments.addAll(filter.arguments());
        arguments.add(userId);
        String restriction = "";
        if (ids != null && !ids.isEmpty()) {
            restriction = " AND n.id IN (" + placeholders(ids.size()) + ")";
            arguments.addAll(ids);
        }
        jdbc.update("INSERT INTO app_notification_read (notification_id, user_id) "
                + "SELECT n.id, CAST(? AS VARCHAR(255)) FROM app_notification n WHERE " + filter.where()
                + " AND NOT EXISTS (SELECT 1 FROM app_notification_read r"
                + " WHERE r.notification_id = n.id AND r.user_id = ?)" + restriction, arguments.toArray());
    }

    private record Filter(String where, List<Object> arguments) {
    }

    private Filter visibleTo(String tenantId, String userId, List<String> groups) {
        List<Object> arguments = new ArrayList<>();
        StringBuilder where = new StringBuilder("n.tenant_id = ? AND (n.recipient_user = ?");
        arguments.add(tenantId);
        arguments.add(userId);
        if (!groups.isEmpty()) {
            where.append(" OR n.recipient_group IN (").append(placeholders(groups.size())).append(')');
            arguments.addAll(groups);
        }
        where.append(") AND n.created_at >= ?");
        arguments.add(Instant.now().minus(HISTORY_DAYS, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC));
        // Group notifications are shared rows, so muted types are filtered when reading.
        List<String> muted = preferences.get(tenantId, userId).mutedTypes();
        if (!muted.isEmpty()) {
            where.append(" AND n.type NOT IN (").append(placeholders(muted.size())).append(')');
            arguments.addAll(muted);
        }
        return new Filter(where.toString(), arguments);
    }

    private static String placeholders(int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }

    private static String limit(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
