package com.acme.salary.shared.web;

import java.util.Map;

import com.acme.salary.authentication.application.InvalidCredentialsException;
import com.acme.salary.authentication.application.MissingCredentialsException;
import com.acme.salary.employee.application.DuplicateEmployeeCodeException;
import com.acme.salary.employee.application.EmployeeNotFoundException;
import com.acme.salary.employee.application.EmployeeValidationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates application and HTTP binding exceptions into the standard {@link ApiError} envelope.
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MissingCredentialsException.class)
    ResponseEntity<ApiError> handleMissingCredentials(MissingCredentialsException ex) {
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
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiError.of("INTERNAL_ERROR", "An unexpected error occurred"));
    }
}
