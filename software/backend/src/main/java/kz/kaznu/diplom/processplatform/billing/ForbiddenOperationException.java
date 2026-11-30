package kz.kaznu.diplom.processplatform.billing;

/** The caller may not perform the operation; the message is shown to the user. */
public class ForbiddenOperationException extends RuntimeException {
    public ForbiddenOperationException(String message) {
        super(message);
    }
}
