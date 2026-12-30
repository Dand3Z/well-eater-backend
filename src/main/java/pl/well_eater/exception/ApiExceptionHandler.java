package pl.well_eater.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;

/** The only place that turns exceptions into error responses; Spring Security errors are delegated here too. */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handle(ApiException exception, HttpServletRequest request) {
        return respond(exception.code, request, exception.fieldErrors);
    }

    @ExceptionHandler(TooManyAttemptsException.class)
    ResponseEntity<Object> handle(TooManyAttemptsException exception, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfter().plusMillis(999).toSeconds()));
        return respond(ErrorCode.TOO_MANY_ATTEMPTS, 429, headers, request, List.of());
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> handle(AuthenticationException exception, HttpServletRequest request) {
        if (exception instanceof InternalAuthenticationServiceException) {
            return handleUnexpected(exception, request);
        }
        return respond(exception instanceof BadCredentialsException
                ? ErrorCode.INVALID_CREDENTIALS : ErrorCode.AUTHENTICATION_REQUIRED, request, List.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handle(AccessDeniedException exception, HttpServletRequest request) {
        return respond(ErrorCode.ACCESS_DENIED, request, List.of());
    }

    /** Two identical requests at once: the database accepts only the first one. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handle(DataIntegrityViolationException exception, HttpServletRequest request) {
        if (exception.getCause() instanceof ConstraintViolationException violation
                && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
            return respond(ErrorCode.RESOURCE_CONFLICT, request, List.of());
        }
        return handleUnexpected(exception, request);
    }

    /** Another request changed or removed the same row first, or the database broke a deadlock. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    ResponseEntity<Object> handle(ConcurrencyFailureException exception, HttpServletRequest request) {
        log.warn("Concurrent change in {} {}: {}", request.getMethod(), request.getRequestURI(), exception.getClass().getSimpleName());
        return respond(ErrorCode.CONCURRENT_CHANGE, request, List.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected error in {} {}", request.getMethod(), request.getRequestURI(), exception);
        return respond(ErrorCode.INTERNAL_ERROR, request, List.of());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<ApiProblem.FieldProblem> fieldErrors = exception.getFieldErrors().stream().map(ApiExceptionHandler::describe).toList();
        return respond(ErrorCode.VALIDATION_FAILED, ((ServletWebRequest) request).getRequest(), fieldErrors);
    }

    /** Remaining Spring MVC exceptions: unreadable body, wrong parameter type, unsupported method and similar. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest webRequest) {
        HttpServletRequest request = ((ServletWebRequest) webRequest).getRequest();
        if (status.is5xxServerError()) {
            return handleUnexpected(exception, request);
        }
        return respond(codeFor(status.value()), status.value(), headers, request, List.of());
    }

    static ErrorCode codeFor(int status) {
        return switch (status) {
            case 401 -> ErrorCode.AUTHENTICATION_REQUIRED;
            case 403 -> ErrorCode.ACCESS_DENIED;
            case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
            default -> status < 500 ? ErrorCode.MALFORMED_REQUEST : ErrorCode.INTERNAL_ERROR;
        };
    }

    /** Never includes the rejected value, which may be a password. */
    private static ApiProblem.FieldProblem describe(FieldError error) {
        return switch (String.valueOf(error.getCode())) {
            case "NotBlank", "NotNull", "NotEmpty" ->
                    new ApiProblem.FieldProblem(error.getField(), "REQUIRED", "To pole jest wymagane.");
            case "Size" -> isShorterThanMinimum(error)
                    ? new ApiProblem.FieldProblem(error.getField(), "TOO_SHORT", "Wartość jest za krótka.")
                    : new ApiProblem.FieldProblem(error.getField(), "TOO_LONG", "Wartość jest za długa.");
            case "Positive" ->
                    new ApiProblem.FieldProblem(error.getField(), "POSITIVE_REQUIRED", "Wartość musi być większa od zera.");
            case "PositiveOrZero" ->
                    new ApiProblem.FieldProblem(error.getField(), "NOT_NEGATIVE_REQUIRED", "Wartość nie może być ujemna.");
            default -> new ApiProblem.FieldProblem(error.getField(), "INVALID", "Nieprawidłowa wartość.");
        };
    }

    private static boolean isShorterThanMinimum(FieldError error) {
        int minimum = error.unwrap(ConstraintViolation.class).getConstraintDescriptor().getAttributes().get("min") instanceof Integer min ? min : 0;
        return error.getRejectedValue() instanceof String value && value.length() < minimum;
    }

    private static ResponseEntity<Object> respond(ErrorCode code, HttpServletRequest request, List<ApiProblem.FieldProblem> fieldErrors) {
        HttpHeaders headers = new HttpHeaders();
        if (code.status.value() == 401) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return respond(code, code.status.value(), headers, request, fieldErrors);
    }

    private static ResponseEntity<Object> respond(ErrorCode code, int status, HttpHeaders headers, HttpServletRequest request,
                                                  List<ApiProblem.FieldProblem> fieldErrors) {
        if (status < 500) {
            log.info("{} {} rejected: {} {}", request.getMethod(), request.getRequestURI(), status, code);
        }
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ApiProblem.of(code, status, request.getRequestURI(), RequestIdFilter.of(request), fieldErrors));
    }
}
