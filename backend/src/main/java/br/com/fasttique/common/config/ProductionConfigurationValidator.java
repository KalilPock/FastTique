package br.com.fasttique.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
@Profile("prod")
public class ProductionConfigurationValidator {

    private static final Set<String> NON_PRODUCTION_ENVIRONMENTS = Set.of("local", "dev", "test");
    private static final Set<String> PLACEHOLDER_MARKERS = Set.of("change-me", "dev-only", "test-only", "placeholder");

    private final String deploymentEnvironment;
    private final String paymentMode;
    private final String mercadoPagoClientId;
    private final String mercadoPagoClientSecret;
    private final String mercadoPagoWebhookSecret;
    private final String mercadoPagoNotificationUrl;
    private final String mercadoPagoOauthRedirectUri;
    private final String credentialKey;
    private final String jwtSecret;
    private final String brevoApiKey;
    private final String frontendUrl;
    private final String corsOrigins;

    public ProductionConfigurationValidator(
            @Value("${app.deployment.environment:production}") String deploymentEnvironment,
            @Value("${app.payment.mode:}") String paymentMode,
            @Value("${app.mercado-pago.client-id:}") String mercadoPagoClientId,
            @Value("${app.mercado-pago.client-secret:}") String mercadoPagoClientSecret,
            @Value("${app.mercado-pago.webhook-secret:}") String mercadoPagoWebhookSecret,
            @Value("${app.mercado-pago.notification-url:}") String mercadoPagoNotificationUrl,
            @Value("${app.mercado-pago.oauth-redirect-uri:}") String mercadoPagoOauthRedirectUri,
            @Value("${app.crypto.credential-key:}") String credentialKey,
            @Value("${app.security.jwt-secret:}") String jwtSecret,
            @Value("${app.brevo.api-key:}") String brevoApiKey,
            @Value("${app.frontend-url:}") String frontendUrl,
            @Value("${app.cors.allowed-origins:}") String corsOrigins) {
        this.deploymentEnvironment = deploymentEnvironment;
        this.paymentMode = paymentMode;
        this.mercadoPagoClientId = mercadoPagoClientId;
        this.mercadoPagoClientSecret = mercadoPagoClientSecret;
        this.mercadoPagoWebhookSecret = mercadoPagoWebhookSecret;
        this.mercadoPagoNotificationUrl = mercadoPagoNotificationUrl;
        this.mercadoPagoOauthRedirectUri = mercadoPagoOauthRedirectUri;
        this.credentialKey = credentialKey;
        this.jwtSecret = jwtSecret;
        this.brevoApiKey = brevoApiKey;
        this.frontendUrl = frontendUrl;
        this.corsOrigins = corsOrigins;
        validate();
    }

    private void validate() {
        if (NON_PRODUCTION_ENVIRONMENTS.contains(normalize(deploymentEnvironment))) {
            return;
        }

        List<String> errors = new ArrayList<>();
        if (!"mercadopago".equals(normalize(paymentMode))) {
            errors.add("PAYMENT_MODE deve ser 'mercadopago' em produção");
        }
        requireText(errors, "MP_CLIENT_ID", mercadoPagoClientId);
        requireText(errors, "MP_CLIENT_SECRET", mercadoPagoClientSecret);
        requireText(errors, "MP_WEBHOOK_SECRET", mercadoPagoWebhookSecret);
        requireHttps(errors, "MP_NOTIFICATION_URL", mercadoPagoNotificationUrl);
        requireHttps(errors, "MP_OAUTH_REDIRECT_URI", mercadoPagoOauthRedirectUri);
        requireStrongSecret(errors, "CRED_KEY", credentialKey);
        requireStrongSecret(errors, "JWT_SECRET", jwtSecret);
        requireText(errors, "BREVO_KEY", brevoApiKey);
        requireHttps(errors, "FRONTEND_URL", frontendUrl);
        requirePublicCorsOrigins(errors, corsOrigins);

        if (!errors.isEmpty()) {
            throw new IllegalStateException("Configuração de produção inválida: " + String.join("; ", errors));
        }
    }

    private void requireText(List<String> errors, String name, String value) {
        if (!StringUtils.hasText(value)) {
            errors.add(name + " é obrigatório");
        }
    }

    private void requireStrongSecret(List<String> errors, String name, String value) {
        if (!StringUtils.hasText(value)) {
            errors.add(name + " é obrigatório");
            return;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (String marker : PLACEHOLDER_MARKERS) {
            if (normalized.contains(marker)) {
                errors.add(name + " não pode usar valor de exemplo");
                return;
            }
        }
        if (value.trim().length() < 32) {
            errors.add(name + " deve ter pelo menos 32 caracteres");
        }
    }

    private void requireHttps(List<String> errors, String name, String value) {
        if (!StringUtils.hasText(value)) {
            errors.add(name + " é obrigatório");
            return;
        }
        try {
            URI uri = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !StringUtils.hasText(uri.getHost())) {
                errors.add(name + " deve ser uma URL HTTPS pública");
            }
            if (isLocalHost(uri.getHost())) {
                errors.add(name + " não pode apontar para localhost");
            }
        } catch (IllegalArgumentException exception) {
            errors.add(name + " não é uma URL válida");
        }
    }

    private void requirePublicCorsOrigins(List<String> errors, String value) {
        if (!StringUtils.hasText(value)) {
            errors.add("CORS_ORIGINS é obrigatório");
            return;
        }
        for (String origin : value.split(",")) {
            String trimmed = origin.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                URI uri = URI.create(trimmed);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || !StringUtils.hasText(uri.getHost())) {
                    errors.add("CORS_ORIGINS deve conter apenas origins HTTPS");
                    return;
                }
                if (isLocalHost(uri.getHost())) {
                    errors.add("CORS_ORIGINS não pode conter localhost");
                    return;
                }
            } catch (IllegalArgumentException exception) {
                errors.add("CORS_ORIGINS contém origin inválida: " + trimmed);
                return;
            }
        }
    }

    private boolean isLocalHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        return normalized.equals("localhost") || normalized.equals("127.0.0.1") || normalized.equals("::1");
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
