package br.com.fasttique.payment.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Everything the domain needs to create a Pix charge through any gateway.
 * Amounts are integer cents; the adapter converts to the decimal shape the
 * gateway expects (contracts/api-contracts.md §3.2).
 */
public record CreatePixChargeCommand(
        UUID orderId,
        UUID organizationId,
        GatewayProvider provider,
        int totalChargedCents,
        int platformFeeCents,
        Instant expiresAt,
        String description,
        String payerName,
        String payerEmail,
        String payerCpf,
        String notificationUrl,
        String organizerAccessToken) {
}
