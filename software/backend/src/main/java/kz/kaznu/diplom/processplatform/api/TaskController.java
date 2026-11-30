package kz.kaznu.diplom.processplatform.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kz.kaznu.diplom.processplatform.api.dto.CompleteTaskRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskPageResponse;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final ProcessTaskService taskService;
    private final TenantIdResolver tenantIdResolver;

    public TaskController(ProcessTaskService taskService, TenantIdResolver tenantIdResolver) {
        this.taskService = taskService;
        this.tenantIdResolver = tenantIdResolver;
    }

    @GetMapping
    public TaskPageResponse list(
            Authentication authentication,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Size(max = 200) String q) {
        String tenantId = tenantIdResolver.requireTenantId(authentication);
        String subject = tenantIdResolver.requireSubject(authentication);
        return taskService.listAssigned(
                tenantId, subject, tenantIdResolver.resolveGroups(authentication), q, page, size);
    }

    @PostMapping("/{taskId}/claim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void claim(Authentication authentication, @PathVariable String taskId) {
        taskService.claim(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                tenantIdResolver.resolveGroups(authentication),
                taskId);
    }

    @PostMapping("/{taskId}/unclaim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unclaim(Authentication authentication, @PathVariable String taskId) {
        taskService.unclaim(
                tenantIdResolver.requireTenantId(authentication),
                tenantIdResolver.requireSubject(authentication),
                taskId);
    }

    @PostMapping("/{taskId}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(
            Authentication authentication,
            @PathVariable String taskId,
            @Valid @RequestBody CompleteTaskRequest request) {
        String tenantId = tenantIdResolver.requireTenantId(authentication);
        String subject = tenantIdResolver.requireSubject(authentication);
        taskService.completeAssigned(tenantId, subject, taskId, request.variablesOrEmpty());
    }
}
