package kz.kaznu.diplom.processplatform.escalation;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;

/** Checks the task deadlines periodically. The engine's async executor is not needed for this. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "process-platform.escalation.enabled", havingValue = "true", matchIfMissing = true)
public class EscalationScheduler {

    private final EscalationService escalationService;

    public EscalationScheduler(EscalationService escalationService) {
        this.escalationService = escalationService;
    }

    @Scheduled(
            initialDelayString = "${process-platform.escalation.interval:PT1M}",
            fixedDelayString = "${process-platform.escalation.interval:PT1M}")
    void checkDeadlines() {
        escalationService.run(Instant.now());
    }
}
