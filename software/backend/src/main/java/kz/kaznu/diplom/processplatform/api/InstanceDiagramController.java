package kz.kaznu.diplom.processplatform.api;

import kz.kaznu.diplom.processplatform.api.dto.InstanceDiagramResponse;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import kz.kaznu.diplom.processplatform.service.InstanceDiagramService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class InstanceDiagramController {

    private final InstanceDiagramService instanceDiagramService;
    private final TenantIdResolver tenantIdResolver;

    public InstanceDiagramController(
            InstanceDiagramService instanceDiagramService,
            TenantIdResolver tenantIdResolver) {
        this.instanceDiagramService = instanceDiagramService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @GetMapping("/process-instances/{instanceId}/diagram")
    public InstanceDiagramResponse diagram(
            Authentication authentication,
            @PathVariable String instanceId) {
        return instanceDiagramService.get(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                instanceId);
    }
}
