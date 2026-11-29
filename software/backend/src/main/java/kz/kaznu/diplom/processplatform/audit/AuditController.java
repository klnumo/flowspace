package kz.kaznu.diplom.processplatform.audit;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/audit")
public class AuditController {

    private final AuditService auditService;
    private final TenantIdResolver tenantIdResolver;

    public AuditController(AuditService auditService, TenantIdResolver tenantIdResolver) {
        this.auditService = auditService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_process:write')")
    public AuditPageResponse list(
            Authentication authentication,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Pattern(regexp = "[A-Z_]{0,64}") String action) {
        return auditService.list(tenantIdResolver.requireTenantId(authentication), action, page, size);
    }
}
