package kz.kaznu.diplom.processplatform.api;

import jakarta.validation.ConstraintViolationException;
import kz.kaznu.diplom.processplatform.ai.AIProviderException;
import kz.kaznu.diplom.processplatform.ai.InvalidProcessDraftException;
import kz.kaznu.diplom.processplatform.billing.ForbiddenOperationException;
import kz.kaznu.diplom.processplatform.billing.PlanLimitException;
import kz.kaznu.diplom.processplatform.collab.AttachmentTooLargeException;
import kz.kaznu.diplom.processplatform.security.InvalidTenantClaimException;
import org.flowable.common.engine.api.FlowableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    ProblemDetail handleNotFound(ResourceNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(InvalidProcessDefinitionException.class)
    ProblemDetail handleInvalidProcessDefinition(InvalidProcessDefinitionException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(InvalidTenantClaimException.class)
    ProblemDetail handleInvalidTenant(InvalidTenantClaimException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, exception.getMessage());
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class,
            ConstraintViolationException.class
    })
    ProblemDetail handleInvalidRequest(Exception exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The request body is invalid or does not satisfy the input constraints.");
    }

    @ExceptionHandler(FlowableException.class)
    ProblemDetail handleFlowableFailure(FlowableException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "The process engine could not complete the requested operation.");
    }

    @ExceptionHandler(InvalidRequestException.class)
    ProblemDetail handleRejectedRequest(InvalidRequestException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(PlanLimitException.class)
    ProblemDetail handlePlanLimit(PlanLimitException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.PAYMENT_REQUIRED, exception.getMessage());
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    ProblemDetail handleForbiddenOperation(ForbiddenOperationException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, exception.getMessage());
    }

    @ExceptionHandler(AttachmentTooLargeException.class)
    ProblemDetail handleLargeAttachment(AttachmentTooLargeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, exception.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail handleLargeUpload(MaxUploadSizeExceededException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, "Файл слишком большой.");
    }

    @ExceptionHandler(AIProviderException.class)
    ProblemDetail handleAIProviderFailure(AIProviderException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage());
    }

    @ExceptionHandler(InvalidProcessDraftException.class)
    ProblemDetail handleInvalidDraft(InvalidProcessDraftException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage());
    }
}
