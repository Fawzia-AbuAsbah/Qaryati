package com.qaryati.common;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class RequestCorrelationFilterTest {
    private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

    @Test
    void createsDistinctIdsAndLogsOnlySafeRequestMetadata(CapturedOutput output) throws Exception {
        var request = new MockHttpServletRequest("GET", "/private-fixture");
        request.setQueryString("query=do-not-log-query");
        request.addHeader("Authorization", "do-not-log-authorization");
        request.addHeader("X-Request-ID", "do-not-trust-client-id");
        List<String> identifiers = new ArrayList<>();

        for (int index = 0; index < 2; index++) {
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (incoming, outgoing) -> {
                var id = RequestCorrelationFilter.currentId();
                assertEquals(id, UUID.fromString(id).toString());
                identifiers.add(id);
                response.setStatus(403);
            });
            assertNull(RequestCorrelationFilter.currentId());
            assertTrue(response.getHeaderNames().isEmpty());
        }

        assertNotEquals(identifiers.get(0), identifiers.get(1));
        for (String id : identifiers) {
            assertTrue(output.getAll().contains("correlationId=" + id + " status=403"));
        }
        assertFalse(output.getAll().contains("/private-fixture"));
        assertFalse(output.getAll().contains("do-not-"));
    }

    @Test
    void clearsContextAndPreservesExceptionWithoutLoggingItsMessage(CapturedOutput output) {
        var failure = new ServletException("do-not-log-exception");
        var thrown = assertThrows(ServletException.class, () -> filter.doFilter(
                new MockHttpServletRequest(), new MockHttpServletResponse(), (request, response) -> {
                    assertNotNull(RequestCorrelationFilter.currentId());
                    throw failure;
                }));
        assertSame(failure, thrown);
        assertNull(RequestCorrelationFilter.currentId());
        assertTrue(output.getAll().contains("HTTP request failed correlationId="));
        assertFalse(output.getAll().contains("do-not-log-exception"));
    }
}
