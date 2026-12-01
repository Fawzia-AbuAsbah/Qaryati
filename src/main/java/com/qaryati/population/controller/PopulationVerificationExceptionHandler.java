package com.qaryati.population.controller;

import com.qaryati.common.response.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** Scoped to the verification controller; never echoes request bodies, tokens or reasons. */
@RestControllerAdvice(assignableTypes = PopulationVerificationController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PopulationVerificationExceptionHandler {
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> failure(Exception failure, HttpServletRequest request) {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        String message = "Unexpected error";
        if (failure instanceof AuthenticationException) {
            status = HttpStatus.UNAUTHORIZED; message = "Authentication required";
        } else if (failure instanceof AccessDeniedException) {
            status = HttpStatus.FORBIDDEN; message = "ADMIN permission required";
        } else if (failure instanceof ResponseStatusException response) {
            status = HttpStatus.valueOf(response.getStatusCode().value()); message = response.getReason();
        } else if (failure instanceof MethodArgumentNotValidException || failure instanceof ServletRequestBindingException
                || failure instanceof HttpMessageNotReadableException || failure instanceof MethodArgumentTypeMismatchException) {
            status = HttpStatus.BAD_REQUEST; message = "Invalid population verification request";
        }
        return ResponseEntity.status(status).body(new ApiErrorResponse(Instant.now(), status.value(),
                status.getReasonPhrase(), message, request.getRequestURI()));
    }
}
