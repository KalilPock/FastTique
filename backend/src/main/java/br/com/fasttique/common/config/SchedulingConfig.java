package br.com.fasttique.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the 30 s {@code OrderExpirationJob} and asynchronous post-commit
 * transactional e-mail delivery on virtual threads.
 */
@Configuration
@EnableScheduling
@EnableAsync
public class SchedulingConfig {
}
