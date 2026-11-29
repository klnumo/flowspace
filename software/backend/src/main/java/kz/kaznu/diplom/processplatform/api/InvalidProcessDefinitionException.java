package kz.kaznu.diplom.processplatform.api;

public class InvalidProcessDefinitionException extends RuntimeException {

    public InvalidProcessDefinitionException(String message) {
        super(message);
    }
}
