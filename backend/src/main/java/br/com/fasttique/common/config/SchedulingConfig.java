package br.com.fasttique.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the 30 s {@code OrderExpirationJob} and other scheduled work for the
 * MVP. Declared explicitly here so the scheduling contract is visible at the
 * configuration layer.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
