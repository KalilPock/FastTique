package br.com.fasttique.sales.service;

import br.com.fasttique.sales.domain.Order;

/**
 * Result of a stock reservation. {@code replayed} is true when the same
 * {@code Idempotency-Key} already produced an order for the event.
 */
public record ReservationResult(Order order, String lotName, boolean replayed) {
}
