package kz.kaznu.diplom.processplatform.ai;

import jakarta.validation.Valid;
import kz.kaznu.diplom.processplatform.audit.AuditService;
import kz.kaznu.diplom.processplatform.billing.BillingService;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.function.Supplier;

@RestController
@RequestMapping("/api/v1/ai")
public class ProcessDraftController {

    private final ProcessDraftService processDraftService;

    private final AuditService auditService;
    private final TenantIdResolver tenantIdResolver;
    private final BillingService billingService;

    public ProcessDraftController(
            ProcessDraftService processDraftService,
            AuditService auditService,
            TenantIdResolver tenantIdResolver,
            BillingService billingService) {
        this.billingService = billingService;
        this.processDraftService = processDraftService;
        this.auditService = auditService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @PostMapping("/process-drafts")
    @ResponseStatus(HttpStatus.OK)
    @PreAuthorize("hasAuthority('SCOPE_process:write')")
    public ProcessDraftResponse generate(
            Authentication authentication,
            @Valid @RequestBody ProcessDraftRequest request) {
        return metered(authentication, "AI_DRAFT_GENERATED",
                () -> processDraftService.generate(request.description()));
    }

    @PostMapping("/process-drafts/refine")
    @ResponseStatus(HttpStatus.OK)
    @PreAuthorize("hasAuthority('SCOPE_process:write')")
    public ProcessDraftResponse refine(
            Authentication authentication,
            @Valid @RequestBody ProcessRefineRequest request) {
        return metered(authentication, "AI_DRAFT_REFINED", () -> processDraftService.refine(request));
    }

    /** Counts the generation against the tariff limit; a failed generation does not consume it. */
    private ProcessDraftResponse metered(
            Authentication authentication, String action, Supplier<ProcessDraftResponse> generation) {
        String reservation = billingService.reserveAiGeneration(tenantIdResolver.requireTenantId(authentication));
        ProcessDraftResponse draft;
        try {
            draft = generation.get();
        } catch (RuntimeException exception) {
            billingService.release(reservation);
            throw exception;
        }
        return audited(authentication, action, draft);
    }

    /** Only the fact of a successful draft is recorded: no description or instruction text. */
    private ProcessDraftResponse audited(Authentication authentication, String action, ProcessDraftResponse draft) {
        auditService.record(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                action,
                "AI_DRAFT",
                draft.dsl().path("process").path("key").asText("draft"),
                null);
        return draft;
    }
}
