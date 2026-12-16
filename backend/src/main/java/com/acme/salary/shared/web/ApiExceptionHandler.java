package com.acme.salary.shared.web;

import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.util.Map;

import com.acme.salary.authentication.application.AuthenticationInfrastructureException;
import com.acme.salary.authentication.application.InvalidCredentialsException;
import com.acme.salary.authentication.application.LoginThrottledException;
import com.acme.salary.authentication.application.LoginValidationException;
import com.acme.salary.employee.application.DuplicateEmployeeCodeException;
import com.acme.salary.employee.application.EmployeeNotFoundException;
import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.application.StaleEmployeeVersionException;
import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Translates application and HTTP binding exceptions into the standard {@link ApiError} envelope.
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final int SQLITE_BUSY = 5;
    private static final int SQLITE_LOCKED = 6;

    @ExceptionHandler(LoginValidationException.class)
    ResponseEntity<ApiError> handleLoginValidation(LoginValidationException ex) {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION", ex.getMessage(), ex.fieldErrors()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("Rejected malformed JSON request body");
        return ResponseEntity.badRequest()
                .body(ApiError.of("VALIDATION", "Malformed request body"));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiError.of("UNAUTHENTICATED", ex.getMessage()));
    }

    @ExceptionHandler(LoginThrottledException.class)
    ResponseEntity<ApiError> handleLoginThrottled(LoginThrottledException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.retryAfterSeconds()))
                .cacheControl(CacheControl.noStore())
                .body(ApiError.of("TOO_MANY_REQUESTS", ex.getMessage()));
    }

    @ExceptionHandler(AuthenticationInfrastructureException.class)
    ResponseEntity<ApiError> handleAuthenticationInfrastructure(
            AuthenticationInfrastructureException ex,
            HttpServletRequest request) {
        log.error("Authentication infrastructure failure for {} {} ({})", request.getMethod(),
                request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE),
                NestedExceptionUtils.getMostSpecificCause(ex).getClass().getSimpleName());
        if (isTemporaryUnavailability(ex)) {
            return serviceUnavailable("Authentication service is temporarily unavailable");
        }
        return internalError();
    }

    @ExceptionHandler(EmployeeValidationException.class)
    ResponseEntity<ApiError> handleEmployeeValidation(EmployeeValidationException ex) {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION", ex.getMessage(), ex.fieldErrors()));
    }

    @ExceptionHandler(DuplicateEmployeeCodeException.class)
    ResponseEntity<ApiError> handleDuplicateEmployee(DuplicateEmployeeCodeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("DUPLICATE_EMPLOYEE_CODE", ex.getMessage(), Map.of("employeeCode", ex.getMessage())));
    }

    @ExceptionHandler(EmployeeNotFoundException.class)
    ResponseEntity<ApiError> handleEmployeeNotFound(EmployeeNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("EMPLOYEE_NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(StaleEmployeeVersionException.class)
    ResponseEntity<ApiError> handleStaleVersion(StaleEmployeeVersionException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("STALE_VERSION", ex.getMessage()));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class, PersistenceException.class})
    ResponseEntity<ApiError> handleDatabaseFailure(Exception ex, HttpServletRequest request) {
        log.error("Database operation failed for {} {} ({})", request.getMethod(),
                request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE),
                NestedExceptionUtils.getMostSpecificCause(ex).getClass().getSimpleName());
        if (isTemporaryUnavailability(ex)) {
            return serviceUnavailable("Service is temporarily unavailable");
        }
        return internalError();
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        if (ex instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.resolve(error.getStatusCode().value());
            String message = status == null ? "Invalid request" : status.getReasonPhrase();
            return ResponseEntity.status(error.getStatusCode())
                    .headers(error.getHeaders())
                    .body(ApiError.of("REQUEST_ERROR", message));
        }
        log.error("Unhandled server exception", ex);
        return internalError();
    }

    private static boolean isTemporaryUnavailability(Throwable ex) {
        for (Throwable current = ex; current != null; current = current.getCause()) {
            if (current instanceof TransientDataAccessException
                    || current instanceof CannotGetJdbcConnectionException
                    || current instanceof SQLTransientException) {
                return true;
            }
            if (current instanceof SQLException sqlEx
                    && (sqlEx.getErrorCode() == SQLITE_BUSY || sqlEx.getErrorCode() == SQLITE_LOCKED)) {
                return true;
            }
        }
        return false;
    }

    private static ResponseEntity<ApiError> serviceUnavailable(String message) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiError.of("SERVICE_UNAVAILABLE", message));
    }

    private static ResponseEntity<ApiError> internalError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of("INTERNAL_ERROR", "An unexpected error occurred"));
    }
}
