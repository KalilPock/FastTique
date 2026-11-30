package br.com.fasttique.sales.domain;

/**
 * A resolved fee rule (before freezing on an order). Immutable value object
 * used by the fee resolver/calculator.
 */
public record FeeRule(
        FeeMode mode,
        int percentBps,
        int fixedCents,
        int minCents,
        boolean passToBuyer) {
}
