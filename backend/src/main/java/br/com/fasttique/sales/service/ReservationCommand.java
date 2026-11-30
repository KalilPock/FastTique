package br.com.fasttique.sales.service;

import java.util.UUID;

/**
 * Input to {@link ReservationService}: an idempotent request to hold N tickets
 * of the event's active lot for the buyer.
 */
public record ReservationCommand(
        String eventSlug,
        UUID idempotencyKey,
        int quantity,
        String buyerName,
        String buyerEmail,
        String buyerCpf) {
}
