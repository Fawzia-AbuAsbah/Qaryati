
package com.qaryati.dataquality.exception;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.qaryati.common.response.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.NoSuchElementException;

@RestControllerAdvice(basePackages = "com.qaryati.dataquality")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DataQualityExceptionHandler {

    @ExceptionHandler(jakarta.validation.ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request data", request);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            NoSuchElementException ex, HttpServletRequest request
    ) {
        String message = ex.getMessage();

        if (message != null && message.startsWith("Source not found")) {
            message = "Source not found";
        }

        return error(HttpStatus.NOT_FOUND, message != null ? message : "Resource not found", request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidData(
            IllegalArgumentException ex, HttpServletRequest request
    ) {
        String message = ex.getMessage();

        return error(HttpStatus.BAD_REQUEST, message != null ? message : "Invalid request data", request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest request
    ) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request data", request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidJson(
            HttpMessageNotReadableException ex, HttpServletRequest request
    ) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request body or source type", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request
    ) {
        return error(HttpStatus.BAD_REQUEST, "Invalid parameter: " + ex.getName(), request);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiErrorResponse> handleConflict(
            IllegalStateException ex, HttpServletRequest request
    ) {
        String message = ex.getMessage();

        return error(HttpStatus.CONFLICT, message != null ? message : "Operation conflict", request);
    }
    private ResponseEntity<ApiErrorResponse> error(HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(status, message, request.getRequestURI()));
    }
}
