package kz.kaznu.diplom.processplatform.api;

import jakarta.validation.Valid;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.ProcessDefinitionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessVersionResponse;
import kz.kaznu.diplom.processplatform.api.dto.ProcessVersionXmlResponse;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/process-definitions")
public class ProcessDefinitionController {

    private final ProcessDefinitionService processDefinitionService;
    private final TenantIdResolver tenantIdResolver;

    public ProcessDefinitionController(
            ProcessDefinitionService processDefinitionService,
            TenantIdResolver tenantIdResolver) {
        this.processDefinitionService = processDefinitionService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @GetMapping
    public List<ProcessDefinitionResponse> list(Authentication authentication) {
        return processDefinitionService.list(tenantIdResolver.requireTenantId(authentication));
    }

    @GetMapping("/{processKey}/versions")
    public List<ProcessVersionResponse> versions(Authentication authentication, @PathVariable String processKey) {
        return processDefinitionService.versions(tenantIdResolver.requireTenantId(authentication), processKey);
    }

    @GetMapping("/{processKey}/versions/{version}")
    public ProcessVersionXmlResponse versionXml(
            Authentication authentication,
            @PathVariable String processKey,
            @PathVariable int version) {
        return processDefinitionService.versionXml(
                tenantIdResolver.requireTenantId(authentication), processKey, version);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProcessDefinitionResponse deploy(
            Authentication authentication,
            @Valid @RequestBody DeployProcessRequest request) {
        return processDefinitionService.deploy(tenantIdResolver.requireTenantId(authentication), request);
    }
}
