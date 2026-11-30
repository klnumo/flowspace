package kz.kaznu.diplom.processplatform.billing;

import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.flowable.engine.RepositoryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.UUID;

/**
 * Tariff plan of a tenant and its limits: published processes, users who may change data (seats, given in the
 * order of first sign-in) and AI generations per calendar month (UTC).
 */
@Service
public class BillingService {

    private static final String AI_GENERATION = "AI_GENERATION";
    /** Stored while the organisation has not chosen a plan: the configured default applies. */
    private static final String NOT_CHOSEN = "DEFAULT";

    private final JdbcTemplate jdbc;
    private final RepositoryService repositoryService;
    private final UserDirectory directory;
    private final AuditService auditService;
    private final TransactionTemplate transaction;
    private final Plan defaultPlan;
    private final boolean enforced;

    public BillingService(
            JdbcTemplate jdbc,
            RepositoryService repositoryService,
            UserDirectory directory,
            AuditService auditService,
            PlatformTransactionManager transactionManager,
            @Value("${process-platform.billing.default-plan:FREE}") Plan defaultPlan,
            @Value("${process-platform.billing.enforced:true}") boolean enforced) {
        this.jdbc = jdbc;
        this.repositoryService = repositoryService;
        this.directory = directory;
        this.auditService = auditService;
        this.transaction = new TransactionTemplate(transactionManager);
        this.defaultPlan = defaultPlan;
        this.enforced = enforced;
    }

    public Plan plan(String tenantId) {
        return jdbc.queryForList("SELECT plan FROM app_tenant_plan WHERE tenant_id = ?", String.class, tenantId)
                .stream()
                .filter(name -> !NOT_CHOSEN.equals(name))
                .map(Plan::valueOf)
                .findFirst()
                .orElse(defaultPlan);
    }

    @Transactional(readOnly = true)
    public BillingResponse overview(CurrentUser user) {
        YearMonth month = YearMonth.now(ZoneOffset.UTC);
        return new BillingResponse(
                plan(user.tenantId()).name(),
                Arrays.stream(Plan.values()).map(BillingResponse.PlanInfo::of).toList(),
                new BillingResponse.Usage(
                        countProcesses(user.tenantId()),
                        directory.countWriters(user.tenantId()),
                        countAiGenerations(user.tenantId(), start(month))),
                start(month),
                start(month.plusMonths(1)),
                user.tenantAdmin(),
                hasSeat(user.tenantId(), user.userId()),
                enforced,
                true);
    }

    /** Demonstration purchase: the plan changes immediately and nothing is charged. */
    @Transactional
    public void changePlan(CurrentUser user, Plan plan) {
        if (!user.tenantAdmin()) {
            throw new ForbiddenOperationException("Менять тариф может только администратор организации.");
        }
        ensureRow(user.tenantId());
        jdbc.update("UPDATE app_tenant_plan SET plan = ?, updated_at = ?, updated_by = ? WHERE tenant_id = ?",
                plan.name(), now(), user.userId(), user.tenantId());
        auditService.record(user.tenantId(), user.userId(), AuditService.PLAN_CHANGED, AuditService.TARGET_TENANT,
                user.tenantId(), "plan=" + plan.name());
    }

    /** Publishing a new process (not a new version of an existing one) needs a free slot. */
    public void requireProcessSlot(String tenantId, String processKey) {
        Plan plan = plan(tenantId);
        if (!enforced || plan.maxProcesses() == null) return;
        boolean exists = repositoryService.createProcessDefinitionQuery()
                .processDefinitionTenantId(tenantId)
                .processDefinitionKey(processKey)
                .count() > 0;
        if (!exists && countProcesses(tenantId) >= plan.maxProcesses()) {
            throw new PlanLimitException("Лимит тарифа " + plan.title() + ": не больше " + plan.maxProcesses()
                    + " процессов. Новые версии существующих процессов публиковать можно. "
                    + "Чтобы добавить процесс, администратор должен сменить тариф.");
        }
    }

    public boolean hasSeat(String tenantId, String userId) {
        Integer limit = plan(tenantId).maxUsers();
        return !enforced || limit == null || directory.writersAhead(tenantId, userId) < limit;
    }

    public void requireSeat(String tenantId, String userId) {
        if (!hasSeat(tenantId, userId)) {
            Plan plan = plan(tenantId);
            throw new PlanLimitException("Лимит тарифа " + plan.title() + ": не больше " + plan.maxUsers()
                    + " пользователей с правом изменений. Вам доступен только просмотр, "
                    + "пока администратор не сменит тариф.");
        }
    }

    /**
     * Counts one AI generation against the monthly limit before it runs, so parallel requests cannot exceed it.
     *
     * @return reservation to {@link #release} if the generation fails
     */
    public String reserveAiGeneration(String tenantId) {
        ensureRow(tenantId);
        String id = UUID.randomUUID().toString();
        transaction.executeWithoutResult(status -> {
            // The row lock serialises concurrent reservations of one tenant.
            jdbc.queryForList("SELECT plan FROM app_tenant_plan WHERE tenant_id = ? FOR UPDATE", tenantId);
            Plan plan = plan(tenantId);
            if (enforced && plan.maxAiGenerations() != null && countAiGenerations(
                    tenantId, start(YearMonth.now(ZoneOffset.UTC))) >= plan.maxAiGenerations()) {
                throw new PlanLimitException("Лимит тарифа " + plan.title() + ": не больше "
                        + plan.maxAiGenerations() + " AI-генераций в месяц. Дождитесь следующего месяца "
                        + "или смените тариф.");
            }
            jdbc.update("INSERT INTO app_usage_event (id, tenant_id, type, occurred_at) VALUES (?, ?, ?, ?)",
                    id, tenantId, AI_GENERATION, now());
        });
        return id;
    }

    public void release(String reservationId) {
        jdbc.update("DELETE FROM app_usage_event WHERE id = ?", reservationId);
    }

    private void ensureRow(String tenantId) {
        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_tenant_plan WHERE tenant_id = ?", Integer.class, tenantId);
        if (rows != null && rows > 0) return;
        try {
            jdbc.update("INSERT INTO app_tenant_plan (tenant_id, plan, updated_at) VALUES (?, ?, ?)",
                    tenantId, NOT_CHOSEN, now());
        } catch (DuplicateKeyException createdConcurrently) {
            // Nothing to do: the row exists.
        }
    }

    private long countProcesses(String tenantId) {
        return repositoryService.createProcessDefinitionQuery()
                .processDefinitionTenantId(tenantId)
                .latestVersion()
                .count();
    }

    private long countAiGenerations(String tenantId, Instant since) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_usage_event WHERE tenant_id = ? AND type = ? AND occurred_at >= ?",
                Long.class, tenantId, AI_GENERATION, since.atOffset(ZoneOffset.UTC));
        return count == null ? 0 : count;
    }

    private static Instant start(YearMonth month) {
        return month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }
}
