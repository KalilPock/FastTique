package br.com.fasttique.payment.port;

/**
 * Outcome of verifying a webhook signature and extracting the fields needed to
 * correlate and audit the delivery (data-model.md §3.8).
 */
public record WebhookVerification(
        boolean valid,
        GatewayProvider provider,
        String eventType,
        String externalId,
        String dedupeKey,
        String reason) {

    public static WebhookVerification valid(GatewayProvider provider, String eventType,
                                            String externalId, String dedupeKey) {
        return new WebhookVerification(true, provider, eventType, externalId, dedupeKey, null);
    }

    public static WebhookVerification invalid(GatewayProvider provider, String reason) {
        return new WebhookVerification(false, provider, null, null, null, reason);
    }
}
