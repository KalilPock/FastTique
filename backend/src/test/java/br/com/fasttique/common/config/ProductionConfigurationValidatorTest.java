package br.com.fasttique.common.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionConfigurationValidatorTest {

    private static final String STRONG_SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void acceptsCompleteProductionConfiguration() {
        assertDoesNotThrow(() -> validator("production", "mercadopago",
                "https://api.fasttique.com.br/webhooks/mercadopago",
                "https://api.fasttique.com.br/api/v1/payment/oauth/callback",
                "brevo-api-key", "https://app.fasttique.com.br", "https://app.fasttique.com.br",
                STRONG_SECRET, STRONG_SECRET));
    }

    @Test
    void rejectsMockModeAndLocalhostInProduction() {
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> validator("production", "mock",
                        "http://localhost:8081/webhook",
                        "http://localhost:8081/callback",
                        "", "http://localhost:4321", "http://localhost:4321",
                        "dev-only-credential-key-change-me", "change-me-with-openssl"));

        assertTrue(exception.getMessage().contains("PAYMENT_MODE"));
        assertTrue(exception.getMessage().contains("MP_NOTIFICATION_URL"));
        assertTrue(exception.getMessage().contains("FRONTEND_URL"));
        assertTrue(exception.getMessage().contains("CORS_ORIGINS"));
        assertTrue(exception.getMessage().contains("CRED_KEY"));
        assertTrue(exception.getMessage().contains("JWT_SECRET"));
        assertTrue(exception.getMessage().contains("BREVO_KEY"));
    }

    @Test
    void localEnvironmentCanUseMockDefaults() {
        assertDoesNotThrow(() -> validator("local", "mock", "", "", "", "", "", "", ""));
    }

    private ProductionConfigurationValidator validator(String environment,
                                                       String mode,
                                                       String notificationUrl,
                                                       String oauthRedirect,
                                                       String brevoApiKey,
                                                       String frontendUrl,
                                                       String cors,
                                                       String credentialKey,
                                                       String jwtSecret) {
        return new ProductionConfigurationValidator(environment, mode,
                "client-id", "client-secret", "webhook-secret",
                notificationUrl, oauthRedirect, credentialKey, jwtSecret, brevoApiKey,
                frontendUrl, cors);
    }
}
