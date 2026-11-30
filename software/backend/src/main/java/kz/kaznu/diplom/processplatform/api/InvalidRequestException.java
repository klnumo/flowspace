package kz.kaznu.diplom.processplatform.api;

/** The request is well formed but cannot be fulfilled; the message is shown to the user. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
