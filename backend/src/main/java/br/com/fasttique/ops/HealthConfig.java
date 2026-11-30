package br.com.fasttique.ops;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Exposes {@code /actuator/health} (public, minimal) and
 * {@code /actuator/health/readiness} (includes the database health contributed
 * by Spring Boot) for UptimeRobot monitoring (Constitution Principle VI).
 */
@Configuration
public class HealthConfig {

    @Bean
    public HealthIndicator fasttiqueHealthIndicator() {
        return () -> Health.up()
                .withDetail("service", "fasttique-backend")
                .build();
    }
}
