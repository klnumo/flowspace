package kz.kaznu.diplom.processplatform.billing;

/**
 * Tariff plans of an organisation. {@code null} limits mean "unlimited". Prices are for demonstration only:
 * no payment is taken.
 */
public enum Plan {
    FREE("Free", 0, 10, 5, 30),
    PRO("Pro", 14_900, 50, 50, 500),
    ENTERPRISE("Enterprise", 59_900, null, null, null);

    private final String title;
    private final int monthlyPriceKzt;
    private final Integer maxProcesses;
    private final Integer maxUsers;
    private final Integer maxAiGenerations;

    Plan(String title, int monthlyPriceKzt, Integer maxProcesses, Integer maxUsers, Integer maxAiGenerations) {
        this.title = title;
        this.monthlyPriceKzt = monthlyPriceKzt;
        this.maxProcesses = maxProcesses;
        this.maxUsers = maxUsers;
        this.maxAiGenerations = maxAiGenerations;
    }

    public String title() {
        return title;
    }

    public int monthlyPriceKzt() {
        return monthlyPriceKzt;
    }

    public Integer maxProcesses() {
        return maxProcesses;
    }

    public Integer maxUsers() {
        return maxUsers;
    }

    public Integer maxAiGenerations() {
        return maxAiGenerations;
    }
}
