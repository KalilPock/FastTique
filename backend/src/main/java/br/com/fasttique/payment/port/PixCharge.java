package br.com.fasttique.payment.port;

import java.time.Instant;

/**
 * Result of creating a Pix charge: the gateway payment id (used for webhook
 * correlation) and the copy-and-paste code rendered client-side as a QR.
 */
public record PixCharge(
        String gatewayPaymentId,
        String copyPaste,
        Instant expiresAt,
        String status) {
}
