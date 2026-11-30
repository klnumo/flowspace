package kz.kaznu.diplom.processplatform.billing;

/** The tariff plan of the organisation does not allow the action. */
public class PlanLimitException extends RuntimeException {
    public PlanLimitException(String message) {
        super(message);
    }
}
