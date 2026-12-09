package com.collab.exception;

import com.collab.ot.OtValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApi(ApiException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(error(exception.getStatus().value(), exception.getCode(), exception.getMessage(),
                        request.getDescription(false), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception, WebRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.badRequest()
                .body(error(400, "VALIDATION_FAILED", "Request validation failed",
                        request.getDescription(false), fields));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException exception, WebRequest request) {
        return ResponseEntity.badRequest()
                .body(error(400, "MALFORMED_REQUEST", "Request body is malformed or contains an invalid delta",
                        request.getDescription(false), null));
    }

    @ExceptionHandler(OtValidationException.class)
    public ResponseEntity<ApiError> handleOt(OtValidationException exception, WebRequest request) {
        return ResponseEntity.badRequest()
                .body(error(400, "INVALID_OPERATION", exception.getMessage(), request.getDescription(false), null));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleConflict(DataIntegrityViolationException exception, WebRequest request) {
        log.warn("Data integrity conflict: {}", exception.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(error(409, "CONFLICT", "The request conflicts with the current state",
                        request.getDescription(false), null));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(error(403, "FORBIDDEN", "You do not have permission to perform this action",
                        request.getDescription(false), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception exception, WebRequest request) {
        log.error("Unhandled API exception", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error(500, "INTERNAL_ERROR", "An unexpected error occurred",
                        request.getDescription(false), null));
    }

    private ApiError error(int status, String code, String message, String path, Map<String, String> fields) {
        return new ApiError(Instant.now(), status, code, message, path.replace("uri=", ""), fields);
    }
}
