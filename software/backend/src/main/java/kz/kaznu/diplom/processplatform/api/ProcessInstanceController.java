package kz.kaznu.diplom.processplatform.api;

import jakarta.validation.Valid;
import kz.kaznu.diplom.processplatform.api.dto.ProcessInstanceResponse;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ProcessInstanceController {

    private final ProcessInstanceService processInstanceService;
    private final TenantIdResolver tenantIdResolver;

    public ProcessInstanceController(
            ProcessInstanceService processInstanceService,
            TenantIdResolver tenantIdResolver) {
        this.processInstanceService = processInstanceService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @PostMapping("/process-definitions/{processKey}/instances")
    @ResponseStatus(HttpStatus.CREATED)
    public ProcessInstanceResponse start(
            Authentication authentication,
            @PathVariable String processKey,
            @Valid @RequestBody StartProcessRequest request) {
        return processInstanceService.start(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                processKey,
                request);
    }

    @GetMapping("/process-instances/{instanceId}")
    public ProcessInstanceResponse get(
            Authentication authentication,
            @PathVariable String instanceId) {
        return processInstanceService.get(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                instanceId);
    }
}
