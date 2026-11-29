package kz.kaznu.diplom.processplatform.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import kz.kaznu.diplom.processplatform.api.dto.ProcessAnalyticsResponse;
import kz.kaznu.diplom.processplatform.api.dto.TaskAnalyticsResponse;
import kz.kaznu.diplom.processplatform.security.TenantIdResolver;
import kz.kaznu.diplom.processplatform.service.ProcessAnalyticsService;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

@RestController
@Validated
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final ProcessAnalyticsService analyticsService;
    private final TenantIdResolver tenantIdResolver;
    private final Clock clock;

    @Autowired
    public AnalyticsController(
            ProcessAnalyticsService analyticsService,
            TenantIdResolver tenantIdResolver) {
        this(analyticsService, tenantIdResolver, Clock.systemUTC());
    }

    AnalyticsController(
            ProcessAnalyticsService analyticsService,
            TenantIdResolver tenantIdResolver,
            Clock clock) {
        this.analyticsService = analyticsService;
        this.tenantIdResolver = tenantIdResolver;
        this.clock = clock;
    }

    @GetMapping("/processes")
    public ProcessAnalyticsResponse processes(
            Authentication authentication,
            @RequestParam(defaultValue = "30") @Min(1) @Max(365) int days) {
        return analyticsService.summarize(
                tenantIdResolver.requireTenantId(authentication),
                days,
                Instant.now(clock));
    }

    @GetMapping(value = "/processes.csv", produces = "text/csv")
    public String processesCsv(
            Authentication authentication,
            @RequestParam(defaultValue = "30") @Min(1) @Max(365) int days) {
        ProcessAnalyticsResponse report = processes(authentication, days);
        StringBuilder csv = new StringBuilder(
                "processDefinitionKey,taskDefinitionKey,taskName,completedCount,"
                        + "averageDurationSeconds,medianDurationSeconds,maxDurationSeconds,overdueCount\n");
        for (TaskAnalyticsResponse task : report.tasks()) {
            csv.append(csvValue(task.processDefinitionKey())).append(',')
                    .append(csvValue(task.taskDefinitionKey())).append(',')
                    .append(csvValue(task.taskName())).append(',')
                    .append(task.completedCount()).append(',')
                    .append(String.format(Locale.ROOT, "%.2f", task.averageDurationSeconds())).append(',')
                    .append(String.format(Locale.ROOT, "%.2f", task.medianDurationSeconds())).append(',')
                    .append(String.format(Locale.ROOT, "%.2f", task.maxDurationSeconds())).append(',')
                    .append(task.overdueCount()).append('\n');
        }
        return csv.toString();
    }

    private static String csvValue(String value) {
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
