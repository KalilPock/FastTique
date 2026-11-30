package br.com.fasttique.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import br.com.fasttique.common.error.ApiProblem;
import br.com.fasttique.common.error.DomainErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;

/**
 * Per-IP rate limiting with Bucket4j, in memory (contracts/api-contracts.md §1).
 * Applies only to the routes listed in the contract; everything else passes
 * through untouched.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public RateLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Rule rule = resolveRule(request);
        if (rule == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String key = rule.name + "|" + clientIp(request);
        Bucket bucket = buckets.computeIfAbsent(key, ignored -> newBucket(rule.limit));
        if (!bucket.tryConsume(1)) {
            response.setStatus(DomainErrorCode.RATE_LIMITED.status().value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setHeader("Retry-After", "60");
            response.setHeader("Cache-Control", "no-store");
            ApiProblem problem = ApiProblem.of(DomainErrorCode.RATE_LIMITED,
                    "Limite de requisições por IP excedido.", traceId());
            objectMapper.writeValue(response.getWriter(), problem);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private Bucket newBucket(int limit) {
        return Bucket.builder()
                .addLimit(Bandwidth.simple(limit, WINDOW))
                .build();
    }

    private Rule resolveRule(HttpServletRequest request) {
        String method = request.getMethod();
        String path = request.getRequestURI();
        if ("POST".equals(method) && matches(path, "/api/v1/public/events/", "/orders")) {
            return new Rule("orders", 10);
        }
        if ("GET".equals(method) && path.startsWith("/api/v1/public/orders/")) {
            return new Rule("order-status", 90);
        }
        if ("POST".equals(method) && path.equals("/api/v1/auth/login")) {
            return new Rule("login", 10);
        }
        if ("POST".equals(method) && path.startsWith("/api/v1/webhooks/")) {
            return new Rule("webhooks", 120);
        }
        return null;
    }

    private boolean matches(String path, String prefix, String suffix) {
        return path.startsWith(prefix) && path.endsWith(suffix);
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String traceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private record Rule(String name, int limit) {
    }
}
