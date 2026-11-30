package kz.kaznu.diplom.processplatform.billing;

import java.time.Instant;
import java.util.List;

/**
 * @param demoPayment always true: changing the plan never charges anybody
 */
public record BillingResponse(
        String plan,
        List<PlanInfo> plans,
        Usage usage,
        Instant periodStart,
        Instant periodEnd,
        boolean canChangePlan,
        boolean hasSeat,
        boolean enforced,
        boolean demoPayment) {

    /** {@code null} limits mean "unlimited". */
    public record PlanInfo(
            String id,
            String title,
            int monthlyPriceKzt,
            Integer maxProcesses,
            Integer maxUsers,
            Integer maxAiGenerations) {

        static PlanInfo of(Plan plan) {
            return new PlanInfo(plan.name(), plan.title(), plan.monthlyPriceKzt(), plan.maxProcesses(),
                    plan.maxUsers(), plan.maxAiGenerations());
        }
    }

    public record Usage(long processes, long users, long aiGenerations) {
    }
}
