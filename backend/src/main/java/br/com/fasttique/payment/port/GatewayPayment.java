package br.com.fasttique.payment.port;

import java.time.Instant;

/**
 * Authoritative payment state re-fetched from the gateway before confirming an
 * order (plan.md D8). {@code amountCents} and {@code externalReference} are used
 * to reject forged or mismatched webhooks.
 */
public record GatewayPayment(
        String gatewayPaymentId,
        String externalReference,
        String status,
        int amountCents,
        Integer gatewayFeeCents,
        Instant approvedAt) {
}
