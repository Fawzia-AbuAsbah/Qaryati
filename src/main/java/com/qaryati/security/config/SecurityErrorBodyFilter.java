package com.qaryati.security.config;

import com.qaryati.common.response.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/** Supplies a body after Spring Security has selected the status and Bearer challenge. */
final class SecurityErrorBodyFilter extends OncePerRequestFilter {
    private final ObjectMapper json;

    SecurityErrorBodyFilter(ObjectMapper json) {
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(request, response);
        if (response.isCommitted() || response.getContentType() != null || "HEAD".equals(request.getMethod())) {
            return;
        }
        HttpStatus status = HttpStatus.resolve(response.getStatus());
        String message;
        if (status == HttpStatus.UNAUTHORIZED) {
            message = "Authentication required";
        } else if (status == HttpStatus.FORBIDDEN) {
            message = "Insufficient permissions";
        } else {
            return;
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ApiErrorResponse.of(status, message, request.getRequestURI()));
    }
}
