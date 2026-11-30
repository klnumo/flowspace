package kz.kaznu.diplom.processplatform.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Append-only audit log of user actions. Entries are written in the caller's transaction, so a rolled
 * back action leaves no record. Only technical identifiers are stored: never pass form variable values
 * or free-text descriptions in {@code details}.
 */
@Service
public class AuditService {

    public static final String PROCESS_PUBLISHED = "PROCESS_PUBLISHED";
    public static final String PROCESS_UPDATED = "PROCESS_UPDATED";
    public static final String INSTANCE_STARTED = "INSTANCE_STARTED";
    public static final String TASK_CLAIMED = "TASK_CLAIMED";
    public static final String TASK_UNCLAIMED = "TASK_UNCLAIMED";
    public static final String TASK_COMPLETED = "TASK_COMPLETED";
    public static final String TASK_DELEGATED = "TASK_DELEGATED";
    public static final String TASK_RETURNED = "TASK_RETURNED";
    public static final String TASK_ESCALATED = "TASK_ESCALATED";
    public static final String PLAN_CHANGED = "PLAN_CHANGED";

    public static final String TARGET_PROCESS_DEFINITION = "PROCESS_DEFINITION";
    public static final String TARGET_PROCESS_INSTANCE = "PROCESS_INSTANCE";
    public static final String TARGET_TASK = "TASK";
    public static final String TARGET_TENANT = "TENANT";

    private static final String SYSTEM_ACTOR = "system";

    private final JdbcTemplate jdbcTemplate;

    public AuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Adds an entry to the log.
     *
     * @param actor   user identifier (JWT subject or local username); if blank, taken from the security context
     * @param details short technical description such as {@code "version=2"}; may be null, no personal data
     */
    @Transactional
    public void record(
            String tenantId,
            String actor,
            String action,
            String targetType,
            String targetId,
            String details) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(targetType, "targetType");
        Objects.requireNonNull(targetId, "targetId");
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof AnonymousAuthenticationToken) {
            authentication = null;
        }
        String resolvedActor = actor;
        if (resolvedActor == null || resolvedActor.isBlank()) {
            resolvedActor = authentication == null ? SYSTEM_ACTOR : authentication.getName();
        }
        jdbcTemplate.update("""
                        INSERT INTO app_audit_log
                            (tenant_id, occurred_at, actor, actor_name, action, target_type, target_id, details)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                tenantId,
                OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS),
                limit(resolvedActor, 255),
                limit(displayName(authentication, resolvedActor), 255),
                action,
                targetType,
                limit(targetId, 255),
                limit(details, 1000));
    }

    /** Newest entries of one tenant, optionally filtered by action. */
    @Transactional(readOnly = true)
    public AuditPageResponse list(String tenantId, String action, int page, int size) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, occurred_at, actor, actor_name, action, target_type, target_id, details
                FROM app_audit_log
                WHERE tenant_id = ?
                """);
        List<Object> arguments = new ArrayList<>();
        arguments.add(tenantId);
        if (action != null && !action.isBlank()) {
            sql.append(" AND action = ?");
            arguments.add(action);
        }
        sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?");
        arguments.add(size + 1);
        arguments.add(Math.multiplyExact((long) page, size));
        List<AuditEntryResponse> entries = jdbcTemplate.query(
                sql.toString(),
                (row, index) -> new AuditEntryResponse(
                        row.getLong("id"),
                        row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                        row.getString("actor"),
                        row.getString("actor_name"),
                        row.getString("action"),
                        row.getString("target_type"),
                        row.getString("target_id"),
                        row.getString("details")),
                arguments.toArray());
        boolean hasNext = entries.size() > size;
        return new AuditPageResponse(page, size, hasNext, hasNext ? List.copyOf(entries.subList(0, size)) : entries);
    }

    /** preferred_username of the current JWT, only when that token belongs to the recorded actor. */
    private static String displayName(Authentication authentication, String actor) {
        if (authentication instanceof JwtAuthenticationToken jwt && actor.equals(jwt.getToken().getSubject())) {
            return jwt.getToken().getClaimAsString("preferred_username");
        }
        return null;
    }

    private static String limit(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
