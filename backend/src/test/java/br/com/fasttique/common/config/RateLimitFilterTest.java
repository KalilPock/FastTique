package br.com.fasttique.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter(new ObjectMapper());

    @Test
    void blocksOrdersAfterTenRequestsPerIp() throws Exception {
        String ip = "203.0.113.10";
        for (int attempt = 1; attempt <= 10; attempt++) {
            MockHttpServletResponse response = call("POST", "/api/v1/public/events/favo-sonoro/orders", ip);
            assertEquals(200, response.getStatus(), "request " + attempt + " should pass");
        }

        MockHttpServletResponse blocked =
                call("POST", "/api/v1/public/events/favo-sonoro/orders", ip);

        assertEquals(429, blocked.getStatus());
        assertEquals("60", blocked.getHeader("Retry-After"));
        assertEquals("application/problem+json", blocked.getContentType());
        assertTrue(blocked.getContentAsString().contains("\"code\":\"RATE_LIMITED\""));
    }

    @Test
    void limitsEachIpIndependently() throws Exception {
        String firstIp = "198.51.100.1";
        for (int attempt = 1; attempt <= 11; attempt++) {
            call("POST", "/api/v1/public/events/favo-sonoro/orders", firstIp);
        }

        MockHttpServletResponse secondIp =
                call("POST", "/api/v1/public/events/favo-sonoro/orders", "198.51.100.2");

        assertEquals(200, secondIp.getStatus());
    }

    @Test
    void limitsLoginAttempts() throws Exception {
        String ip = "192.0.2.20";
        for (int attempt = 1; attempt <= 10; attempt++) {
            call("POST", "/api/v1/auth/login", ip);
        }

        MockHttpServletResponse blocked = call("POST", "/api/v1/auth/login", ip);

        assertEquals(429, blocked.getStatus());
    }

    @Test
    void leavesUnlistedRoutesUntouched() throws Exception {
        String ip = "192.0.2.30";
        for (int attempt = 1; attempt <= 50; attempt++) {
            MockHttpServletResponse response = call("GET", "/api/v1/public/events/favo-sonoro", ip);
            assertEquals(200, response.getStatus());
        }
    }

    private MockHttpServletResponse call(String method, String path, String ip)
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("X-Forwarded-For", ip);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                ((MockHttpServletResponse) servletResponse).setStatus(200));

        return response;
    }
}
