package com.qaryati.security.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import com.qaryati.common.response.ApiErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

/** Counts all login requests, including malformed bodies, before MVC validation. */
public class LoginRateLimitFilter extends OncePerRequestFilter {
    private final LoginRateLimitService rateLimitService;

    private final ObjectMapper json;

    public LoginRateLimitFilter(LoginRateLimitService rateLimitService, ObjectMapper json) {
        this.rateLimitService = rateLimitService;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod())
                || !"/api/v1/auth/login".equals(request.getRequestURI().substring(request.getContextPath().length()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!rateLimitService.allowRequest(request.getRemoteAddr())) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            json.writeValue(response.getOutputStream(), ApiErrorResponse.of(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many login attempts", request.getRequestURI()));
            return;
        }
        filterChain.doFilter(request, response);
    }
}
