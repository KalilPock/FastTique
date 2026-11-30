package br.com.fasttique.sales.domain;

/**
 * Immutable snapshot of the fee rule that was applied to an order, together
 * with the precedence source ({@code EVENT > ORGANIZER > GLOBAL}).
 */
public record FeeSnapshot(
        FeeSource source,
        FeeMode mode,
        int percentBps,
        int fixedCents,
        int minCents,
        boolean passToBuyer) {

    public FeeRule asRule() {
        return new FeeRule(mode, percentBps, fixedCents, minCents, passToBuyer);
    }
}
