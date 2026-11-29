package kz.kaznu.diplom.processplatform.security;

public class InvalidTenantClaimException extends RuntimeException {

    public InvalidTenantClaimException() {
        super("The authenticated token is missing a required tenant or subject claim.");
    }
}
