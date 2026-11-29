package kz.kaznu.diplom.processplatform.bpmnimport;

/** The uploaded file cannot be imported; the message is shown to the user as is. */
public class InvalidBpmnImportException extends RuntimeException {

    public InvalidBpmnImportException(String message) {
        super(message);
    }
}
