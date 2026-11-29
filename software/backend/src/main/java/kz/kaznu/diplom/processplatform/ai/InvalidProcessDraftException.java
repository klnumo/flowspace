package kz.kaznu.diplom.processplatform.ai;

public class InvalidProcessDraftException extends RuntimeException {

    public InvalidProcessDraftException(String message) {
        super(message);
    }

    public InvalidProcessDraftException(String message, Throwable cause) {
        super(message, cause);
    }
}
