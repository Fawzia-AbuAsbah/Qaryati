package com.qaryati.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Correlates synchronous servlet requests and their audit writes. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestCorrelationFilter.class);
    private static final String KEY = "qaryatiRequestId";

    public static String currentId() {
        return MDC.get(KEY);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String previous = currentId();
        String id = UUID.randomUUID().toString();
        long started = System.nanoTime();
        MDC.put(KEY, id);
        try {
            chain.doFilter(request, response);
            LOG.info("HTTP request completed correlationId={} status={} elapsedMs={}",
                    id, response.getStatus(), elapsedMillis(started));
        } catch (IOException | ServletException | RuntimeException failure) {
            LOG.warn("HTTP request failed correlationId={} elapsedMs={}", id, elapsedMillis(started));
            throw failure;
        } finally {
            if (previous == null) MDC.remove(KEY);
            else MDC.put(KEY, previous);
        }
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }
}
